package local.proskurnin.preview;

import android.content.Context;
import android.database.ContentObserver;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;

/** Opt-in Sber experiment. The service and its broadcasts run on the main thread. */
final class SberStandbyNet {
 private static final String TAG="ProskurninStandbyNet";
 private final Context context;
 private final boolean supported;
 private final Handler handler=new Handler(Looper.getMainLooper());
 private final SberStandbyNetPolicy policy=new SberStandbyNetPolicy();
 private PowerManager.WakeLock wake;
 private WifiManager.WifiLock wifi;
 private boolean observing;
 private final Runnable timeout=()->release("timeout");
 private final ContentObserver switchObserver=new ContentObserver(handler){
  @Override public void onChange(boolean selfChange){
   if(!enabled())release("disabled");
  }
 };

 SberStandbyNet(Context c,boolean supported){
  context=c.getApplicationContext();
  this.supported=supported;
 }

 private boolean enabled(){
  if(!supported)return false;
  try{
   int value=Settings.Global.getInt(context.getContentResolver(),
     SberStandbyNetPolicy.GLOBAL_KEY,SberStandbyNetPolicy.DEFAULT);
   return SberStandbyNetPolicy.enabled(supported,value);
  }catch(RuntimeException unavailable){return false;}
 }

 void screenOff(){
  if(!policy.screenOff(enabled()))return;
  try{
   PowerManager pm=context.getSystemService(PowerManager.class);
   WifiManager wm=context.getSystemService(WifiManager.class);
   if(pm==null||pm.isInteractive()||wm==null||!wm.isWifiEnabled()){
    release("unavailable");
    return;
   }
   context.getContentResolver().registerContentObserver(
     Settings.Global.getUriFor(SberStandbyNetPolicy.GLOBAL_KEY),false,switchObserver);
   observing=true;
   if(!enabled()){release("disabled");return;}
   wake=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"proskurnin:standby-net");
   wifi=wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"proskurnin:standby-net");
   wake.setReferenceCounted(false);
   wifi.setReferenceCounted(false);
   // Schedule the pair's release before the platform's independent CPU timeout.
   if(!handler.postDelayed(timeout,SberStandbyNetPolicy.MAX_HOLD_MS-1000)){
    release("handler unavailable");
    return;
   }
   wake.acquire(SberStandbyNetPolicy.MAX_HOLD_MS);
   wifi.acquire();
   if(!wake.isHeld()||!wifi.isHeld()){release("incomplete");return;}
   Log.i(TAG,"screen off -> hold wake+wifi locks");
  }catch(RuntimeException e){release(e.getClass().getSimpleName());}
 }

 void screenOn(){release("screen on");}

 private void release(String reason){
  if(!policy.screenOn())return;
  handler.removeCallbacks(timeout);
  if(observing){
   observing=false;
   try{context.getContentResolver().unregisterContentObserver(switchObserver);}
   catch(RuntimeException e){Log.w(TAG,"observer cleanup failed");}
  }
  try{if(wifi!=null&&wifi.isHeld())wifi.release();}
  catch(RuntimeException e){Log.w(TAG,"Wi-Fi release failed");}
  try{if(wake!=null&&wake.isHeld())wake.release();}
  catch(RuntimeException e){Log.w(TAG,"CPU release failed");}
  wifi=null;
  wake=null;
  Log.i(TAG,"standby ended: "+reason);
 }

 void close(){release("service closed");}
}
