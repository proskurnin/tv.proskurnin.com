package local.proskurnin.preview;

import android.app.*;
import android.content.*;
import android.database.ContentObserver;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiManager;
import android.os.*;
import android.provider.Settings;
import java.io.PrintWriter;

/** Standard on m7332_eu only. No screen-on flag, wakeup alarm, or shutdown capability. */
public final class SberStandbyService extends Service {
 private static final String CHANNEL="network_standby";
 private static SberStandbyService current;
 private final Handler handler=new Handler(Looper.getMainLooper());
 private final SberStandbyNetPolicy policy=new SberStandbyNetPolicy();
 private PowerManager power;
 private PowerManager.WakeLock wake;
 private WifiManager.WifiLock wifi;
 private long seq,start,uptime;
 private boolean listening,observing,ending;
 private ConnectivityManager networkMonitor;
 private final ConnectivityManager.NetworkCallback callback=new ConnectivityManager.NetworkCallback(){
  @Override public void onAvailable(Network n){if(!ending)log("wifi available");}
  @Override public void onLost(Network n){if(!ending)log("wifi lost");}
 };

 // Passive only. Never request another network or send packets during the trial.
 private void observeWifi(){
  ConnectivityManager cm=getSystemService(ConnectivityManager.class);
  try{
   cm.registerNetworkCallback(new NetworkRequest.Builder()
     .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),callback,handler);
   networkMonitor=cm;
  }catch(RuntimeException unavailable){log("wifi observer unavailable");}
 }
 private final BroadcastReceiver events=new BroadcastReceiver(){
  @Override public void onReceive(Context c,Intent i){
   if(Intent.ACTION_SCREEN_ON.equals(i.getAction()))finish("screen on");
   else if(WifiManager.WIFI_STATE_CHANGED_ACTION.equals(i.getAction())){
    int state=i.getIntExtra(WifiManager.EXTRA_WIFI_STATE,WifiManager.WIFI_STATE_UNKNOWN);
    if(state==WifiManager.WIFI_STATE_DISABLED||state==WifiManager.WIFI_STATE_DISABLING)finish("wifi disabled");
   }
  }
 };
 private final ContentObserver change=new ContentObserver(handler){
  @Override public void onChange(boolean selfChange){
   if(!SberStandbyNet.enabled(SberStandbyService.this))finish("disabled");
  }
 };
 private final Runnable deadline=()->finish("limit");
 private final Runnable initial=()->sample("early");
 static void finishActive(String why){if(current!=null)current.finish(why);}
 static void probe(Context c,long id){
  if(current!=null&&current.seq==id)current.sample("timer");
  else SberStandbyProbe.record(c,"timer without service");
 }

 @Override public void onCreate(){
  super.onCreate();
  power=getSystemService(PowerManager.class);
  NotificationManager nm=getSystemService(NotificationManager.class);
  nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Сетевое ожидание",NotificationManager.IMPORTANCE_MIN));
  startForeground(166,new Notification.Builder(this,CHANNEL)
    .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
    .setContentTitle("Сетевое ожидание Sber")
    .setContentText("Проверка Wi-Fi при выключенном экране")
    .setOngoing(true).setShowWhen(false).setLocalOnly(true).build());
 }

 @Override public int onStartCommand(Intent i,int flags,int id){
  if(ending)return START_NOT_STICKY;
  try{
   WifiManager wm=getApplicationContext().getSystemService(WifiManager.class);
   if(!SberStandbyNet.enabled(this)||power.isInteractive()||wm==null||!wm.isWifiEnabled()){
    finish("entry cancelled");
    return START_NOT_STICKY;
   }
   if(!policy.screenOff(true))return START_STICKY;
   SharedPreferences p=SberStandbyProbe.prefs(this);
   int boot=SberStandbyProbe.boot(this);
   long now=SystemClock.elapsedRealtime();
   long saved=p.getLong("active",0);
   boolean resume=saved>0&&SberStandbyNetPolicy.validSession(boot,p.getInt("boot",-1),p.getLong("start",0),now);
   if(i==null&&!resume){
    finish("stale restart");
    return START_NOT_STICKY;
   }
   start=resume?p.getLong("start",now):now;
   uptime=resume?p.getLong("uptime",SystemClock.uptimeMillis()):SystemClock.uptimeMillis();
   seq=resume?saved:p.getLong("seq",0)+1;
   long remaining=SberStandbyNetPolicy.MAX_HOLD_MS-(now-start);
   if(remaining<1000){finish("limit");return START_NOT_STICKY;}
   wake=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"proskurnin:standby-net");
   wifi=wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF,"proskurnin:standby-net");
   wake.setReferenceCounted(false);
   wifi.setReferenceCounted(false);
   wake.acquire(remaining);
   wifi.acquire();
   IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_ON);
   filter.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
   registerReceiver(events,filter);
   listening=true;
   getContentResolver().registerContentObserver(Settings.Global.getUriFor(SberStandbyNetPolicy.GLOBAL_KEY),false,change);
   observing=true;
   current=this;
   p.edit().putLong("active",seq).putLong("seq",seq).putLong("start",start)
      .putLong("uptime",uptime).putInt("boot",boot).apply();
   if(!SberStandbyNet.enabled(this)||power.isInteractive()||!wm.isWifiEnabled()||!held()){
    finish("entry interrupted");
    return START_NOT_STICKY;
   }
   if(!handler.postDelayed(deadline,remaining-500)){
    finish("deadline unavailable");
    return START_NOT_STICKY;
   }
   observeWifi();
   if(now-start<SberStandbyNetPolicy.PROBE_MS){
    try{SberStandbyProbe.schedule(this,seq,start);}catch(RuntimeException e){log("timer unavailable");}
   }
   handler.postDelayed(initial,10000);
   sample(resume?"restored":"hold");
   return START_STICKY;
  }catch(RuntimeException e){
   finish("failed "+e.getClass().getSimpleName());
   return START_NOT_STICKY;
  }
 }

 private boolean held(){return wake!=null&&wake.isHeld()&&wifi!=null&&wifi.isHeld();}
 private void sample(String what){
  if(!policy.held||ending)return;
  if(power.isInteractive()||!held()||SystemClock.elapsedRealtime()-start>=SberStandbyNetPolicy.MAX_HOLD_MS){
   finish("state changed");
   return;
  }
  log(what);
 }
 private void log(String what){
  long elapsed=SystemClock.elapsedRealtime()-start;
  long slept=SberStandbyNetPolicy.suspended(elapsed,SystemClock.uptimeMillis()-uptime);
  SberStandbyProbe.record(this,"session="+seq+" "+what+" locks="+held()+" age_ms="+elapsed+" suspend_ms="+slept);
 }
 private void finish(String why){
  if(ending)return;
  ending=true;
  if(current==this)current=null;
  handler.removeCallbacksAndMessages(null);
  if(policy.screenOn()){
   if(seq>0){
    SberStandbyProbe.prefs(this).edit().remove("active").apply();
    try{SberStandbyProbe.cancel(this,seq);}catch(RuntimeException ignored){}
    log("end "+why);
   }else SberStandbyProbe.record(this,why);
  }
  try{if(wifi!=null&&wifi.isHeld())wifi.release();}catch(RuntimeException ignored){}
  try{if(wake!=null&&wake.isHeld())wake.release();}catch(RuntimeException ignored){}
  if(networkMonitor!=null){
   try{networkMonitor.unregisterNetworkCallback(callback);}catch(RuntimeException ignored){}
  }
  if(listening)unregisterReceiver(events);
  if(observing)getContentResolver().unregisterContentObserver(change);
  stopForeground(true);
  stopSelf();
 }
 @Override public void onDestroy(){finish("service stopped");super.onDestroy();}
 @Override public IBinder onBind(Intent i){return null;}
 @Override protected void dump(java.io.FileDescriptor fd,PrintWriter out,String[] args){
  SberStandbyProbe.dump(this,out);
 }
}
