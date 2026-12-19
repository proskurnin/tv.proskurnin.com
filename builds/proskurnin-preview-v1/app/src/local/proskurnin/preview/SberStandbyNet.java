package local.proskurnin.preview;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.PowerManager;
import android.provider.Settings;

/** Sber-only adapter: keeps Wi-Fi alive while the screen is off. See SberStandbyNetPolicy. */
final class SberStandbyNet {
 static final String TAG="ProskurninStandbyNet";
 final Context context;
 final boolean supported;
 final SberStandbyNetPolicy policy=new SberStandbyNetPolicy();
 PowerManager.WakeLock wake;
 WifiManager.WifiLock wifi;

 SberStandbyNet(Context c,boolean supported){context=c.getApplicationContext();this.supported=supported;}

 boolean enabled(){
  if(!supported)return false;
  int v=Settings.Global.getInt(context.getContentResolver(),SberStandbyNetPolicy.GLOBAL_KEY,1);
  return SberStandbyNetPolicy.enabled(true,v);
 }

 void screenOff(){
  if(!policy.screenOff(enabled()))return;
  try{
   if(wake==null){
    PowerManager pm=(PowerManager)context.getSystemService(Context.POWER_SERVICE);
    wake=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"proskurnin:standby-net");
    wake.setReferenceCounted(false);
   }
   if(wifi==null){
    WifiManager wm=(WifiManager)context.getSystemService(Context.WIFI_SERVICE);
    if(wm!=null){wifi=wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"proskurnin:standby-net");wifi.setReferenceCounted(false);}
   }
   wake.acquire(SberStandbyNetPolicy.MAX_HOLD_MS);
   if(wifi!=null)wifi.acquire();
   android.util.Log.i(TAG,"screen off -> hold wake+wifi locks");
  }catch(RuntimeException e){
   policy.screenOn();release();
   android.util.Log.w(TAG,"locks unavailable: "+e.getClass().getSimpleName());
  }
 }

 void screenOn(){
  if(!policy.screenOn())return;
  release();
  android.util.Log.i(TAG,"screen on -> released locks");
 }

 void release(){
  try{if(wifi!=null&&wifi.isHeld())wifi.release();}catch(RuntimeException ignored){}
  try{if(wake!=null&&wake.isHeld())wake.release();}catch(RuntimeException ignored){}
 }

 void close(){policy.screenOn();release();}
}
