package local.proskurnin.preview;

import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.net.wifi.WifiManager;
import android.os.*;
import android.provider.Settings;
import android.util.Log;
import android.view.Display;

/** Short handoff only. The standby service owns the long-lived locks independently. */
final class SberStandbyNet implements DisplayManager.DisplayListener {
 static final String TAG="ProskurninStandbyNet";
 private final Context context;
 private final boolean supported;
 private final Handler main=new Handler(Looper.getMainLooper());
 private PowerManager.WakeLock bridge;
 private DisplayManager displays;
 private boolean requested;

 SberStandbyNet(Context c,boolean supported){
  context=c.getApplicationContext();
  this.supported=supported;
 }

 static boolean enabled(Context c){
  if(!SberWakePolicy.supported(UniversalProfile.enabled(c),Build.MODEL,Build.DEVICE))return false;
  try{
   return SberStandbyNetPolicy.enabled(true,Settings.Global.getInt(c.getContentResolver(),
     SberStandbyNetPolicy.GLOBAL_KEY,SberStandbyNetPolicy.DEFAULT));
  }catch(RuntimeException e){return false;}
 }

 void listen(){
  if(!supported)return;
  displays=context.getSystemService(DisplayManager.class);
  if(displays!=null)displays.registerDisplayListener(this,main);
  if(!context.getSystemService(PowerManager.class).isInteractive())screenOff();
  else {
   SberStandbyProbe.clearStale(context);
   if(enabled(context))SberStandbyProbe.record(context,"armed");
  }
 }

 // Power is not delivered to all accessibility services. Never consume a key.
 void prepare(){
  if(!supported||requested||!enabled(context))return;
  try{
   if(bridge==null){
    bridge=context.getSystemService(PowerManager.class).newWakeLock(
      PowerManager.PARTIAL_WAKE_LOCK,"proskurnin:standby-handoff");
    bridge.setReferenceCounted(false);
   }
   if(!bridge.isHeld())bridge.acquire(8000);
  }catch(RuntimeException e){Log.w(TAG,"handoff unavailable");}
 }

 public void onDisplayChanged(int id){
  if(id!=Display.DEFAULT_DISPLAY||displays==null)return;
  Display d=displays.getDisplay(id);
  if(d!=null&&d.getState()==Display.STATE_OFF)screenOff();
 }
 public void onDisplayAdded(int id){}
 public void onDisplayRemoved(int id){}

 void screenOff(){
  if(!supported||requested||!enabled(context))return;
  prepare();
  if(context.getSystemService(PowerManager.class).isInteractive())return;
  WifiManager wm=context.getSystemService(WifiManager.class);
  if(wm==null||!wm.isWifiEnabled()){
   SberStandbyProbe.record(context,"wifi unavailable at entry");
   return;
  }
  try{
   context.startForegroundService(new Intent(context,SberStandbyService.class));
   requested=true;
  }catch(RuntimeException e){SberStandbyProbe.record(context,"start failed "+e.getClass().getSimpleName());}
 }

 void screenOn(){
  requested=false;
  releaseBridge();
  if(supported){
   SberStandbyService.finishActive("screen on");
   SberStandbyProbe.clearStale(context);
  }
 }

 private void releaseBridge(){
  if(bridge!=null&&bridge.isHeld())bridge.release();
 }
 void close(){
  if(displays!=null)displays.unregisterDisplayListener(this);
  displays=null;
  releaseBridge();
 }
}
