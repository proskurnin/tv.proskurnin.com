package local.proskurnin.preview;
import android.app.ActivityManager;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.*;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.*;
import org.json.*;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Tells the fleet monitor when this TV turns on or off and how it is doing every 5 minutes while on (16.12.2026).
 * Sends only versions, service flags, Wi-Fi signal level, free memory/storage and the last API results:
 * no SSID, IP, app list, viewing history or user content. Network work runs off the UI thread.
 */
final class TvPresence {
 static final long BEAT_MS=TvPresencePolicy.BEAT_MS;
 private static volatile TvPresence instance;
 private volatile long panelSince;
 private int panelMinutes;
 private final Runnable standby=new Runnable(){
  public void run(){
   if(panelSince==0)return;
   panelEvent("standby");
   handler.postDelayed(this,1800000L);
  }
 };
 private final Runnable waitPanel=new Runnable(){
  public void run(){
   if(!app.getSystemService(PowerManager.class).isInteractive())return;
   if(android.provider.Settings.Global.getInt(app.getContentResolver(),PanelSleep.PANEL,1)==0)
    handler.postDelayed(this,1000);
   else screenOn();
  }
 };
 static void panelUpdating(){
  TvPresence p=instance;
  if(p==null)return;
  p.handler.removeCallbacks(p.standby);
  p.panelSince=0;
  p.handler.post(p.waitPanel);
 }
 static void panelStart(Context c,long start,int minutes){
  start(c);
  TvPresence p=instance;
  if(p==null)return;
  p.handler.removeCallbacks(p.waitPanel);
  p.panelMinutes=minutes;
  p.panelSince=start;
  p.lastSessionS=Math.max(0,start-p.screenOnAt)/1000;
  p.on=false;
  p.wake.reset(false);
  p.bringup.stop();
  p.handler.removeCallbacks(p.beat);
  p.handler.removeCallbacks(p.checkOn);
  p.standby.run();
 }
 static void panelEnd(){
  TvPresence p=instance;
  if(p==null)return;
  p.panelSince=0;
  p.handler.removeCallbacks(p.standby);
  if(p.app.getSystemService(PowerManager.class).isInteractive())p.screenOn();
  else p.send("off",0);
 }
 static void panelFailed(){
  TvPresence p=instance;
  if(p!=null&&p.panelSince!=0)p.panelEvent("poweroff_failed");
 }
 static void panelOff(){
  TvPresence p=instance;
  if(p==null||p.panelSince==0)return;
  try{p.panelEvent("poweroff").get(5,java.util.concurrent.TimeUnit.SECONDS);}
  catch(Exception ignored){}
 }
 private java.util.concurrent.Future<?> panelEvent(String event){
  final long since=panelSince;
  final int minutes=panelMinutes;
  return net.submit(()->{
   if(since==0||panelSince!=since)return;
   try{
    JSONObject body=payload(event);
    JSONObject health=body.getJSONObject("health");
    health.put("standby_keep_wifi",true);
    health.put("standby_poweroff_min",minutes);
    health.put("sleep_s",(SystemClock.elapsedRealtime()-since)/1000);
    if(!event.equals("standby"))health.put("reason","auto_after_sleep");
    try{ApiClient.request(app,"device/status",body);
        if("standby".equals(event))android.util.Log.i("ProskurninPresence","standby sent");}
    catch(ApiClient.LegacyStatusException old){
     if(panelSince==since)ApiClient.request(app,"device/status",payload("off"));
    }
   }catch(Exception e){android.util.Log.w("ProskurninPresence",event+" not sent: "+e.getClass().getSimpleName());}
  });
 }
 final Context app;
 final Handler handler=new Handler(Looper.getMainLooper());
 final ExecutorService net=Executors.newSingleThreadExecutor();
 volatile long screenOnAt=SystemClock.elapsedRealtime();
 volatile long lastSessionS;
 volatile boolean on;
 final TvPresencePolicy.Wake wake=new TvPresencePolicy.Wake();
 final Runnable checkOn=this::tryOn;
 boolean validated;
 final NetBringup bringup;
 boolean connected(){return bringup.sample(null);}
 void tryOn(){
  handler.removeCallbacks(checkOn);
  if(!on||!wake.pending||wake.sending)return;
  validated=connected();
  if(wake.begin(validated))send("on",wake.session);
  else handler.postDelayed(checkOn,5000);
 }
 void networkChanged(){
  if(!on)return;
  boolean ready=connected();
  if(ready&&!validated)tryOn();
  validated=ready;
 }
 final Runnable beat=new Runnable(){public void run(){if(!on)return;if(!wake.pending)send("beat",0);handler.postDelayed(this,BEAT_MS);}};
 final BroadcastReceiver screen=new BroadcastReceiver(){public void onReceive(Context c,Intent i){
  if(Intent.ACTION_SCREEN_ON.equals(i.getAction())){
   if(!NinoPower.screenOn())screenOn();
  }else if(Intent.ACTION_SCREEN_OFF.equals(i.getAction())){
   if(!on || panelSince!=0 || !NinoPower.begin(app,this,()->{
    if(app.getSystemService(PowerManager.class).isInteractive())screenOn();else screenOff();
   }))screenOff();
  }
 }};

 static synchronized void start(Context c){
  if(instance!=null)return;
  try{instance=new TvPresence(c.getApplicationContext());}catch(RuntimeException e){android.util.Log.w("ProskurninPresence","start failed: "+e.getClass().getSimpleName());}
 }
 private TvPresence(Context c){
  app=c;
  bringup=new NetBringup(app);
  IntentFilter f=new IntentFilter(Intent.ACTION_SCREEN_ON);f.addAction(Intent.ACTION_SCREEN_OFF);app.registerReceiver(screen,f);
  try{
   app.getSystemService(ConnectivityManager.class).registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback(){
    public void onCapabilitiesChanged(Network n,NetworkCapabilities caps){networkChanged();}
    public void onLost(Network n){networkChanged();}
   },handler);
  }catch(RuntimeException ignored){} // checkOn also polls until validation.
  PowerManager pm=(PowerManager)app.getSystemService(Context.POWER_SERVICE);
  if(pm==null||pm.isInteractive()){
   if(PanelSleep.supported(app) &&
       android.provider.Settings.Global.getInt(app.getContentResolver(),PanelSleep.PANEL,1)==0)
    handler.post(waitPanel);
   else screenOn();
  }
 }
 void screenOn(){if(on||panelSince!=0)return;on=true;screenOnAt=SystemClock.elapsedRealtime();handler.removeCallbacks(beat);wake.reset(true);bringup.begin(screenOnAt);tryOn();handler.postDelayed(beat,BEAT_MS);}
 void screenOff(){if(!on)return;lastSessionS=(SystemClock.elapsedRealtime()-screenOnAt)/1000;on=false;wake.reset(false);bringup.stop();handler.removeCallbacks(checkOn);handler.removeCallbacks(beat);send("off",0);}
 void send(final String event,final int token){
  final long[] times="on".equals(event)?bringup.report():null;
  net.execute(()->{
   boolean ok=false;
   try{
    JSONObject body=payload(event);
    JSONObject health=body.getJSONObject("health");
    NetBringup.attach(health,times);
    try{ApiClient.request(app,"device/status",body);}
    catch(ApiClient.LegacyStatusException old){
     if(times==null)throw old;
     health.remove("net_ready_ms");
     for(String key:NetBringupPolicy.FIELDS)health.remove(key);
     ApiClient.request(app,"device/status",body);
    }
    ok=true;android.util.Log.i("ProskurninPresence",event+" sent");}
   catch(Exception e){android.util.Log.w("ProskurninPresence",event+" not sent: "+e.getClass().getSimpleName());}
   if("on".equals(event)){
    final boolean delivered=ok;
    handler.post(()->{
     long delay=wake.complete(token,delivered);
     if(delay>=0)handler.postDelayed(checkOn,delay);
    });
   }
  });
 }
 JSONObject payload(String event)throws JSONException{
  SharedPreferences p=app.getSharedPreferences("presence",0);
  int seq=p.getInt("seq",0)+1;p.edit().putInt("seq",seq).apply();
  JSONObject h=new JSONObject();
  String pkg=app.getPackageName();PackageManager pm=app.getPackageManager();
  try{android.content.pm.PackageInfo pi=pm.getPackageInfo(pkg,0);h.put("version",cut(pi.versionName,24));h.put("code",pi.versionCode);}catch(Exception e){}
  h.put("profile",UniversalProfile.enabled(app)?"universal":PreviewProfile.enabled(app)?"preview":"standard");
  h.put("model",cut(Build.MODEL,40));
  long now=SystemClock.elapsedRealtime();
  h.put("uptime_s",now/1000);h.put("screen_on_s",on?(now-screenOnAt)/1000:"off".equals(event)?lastSessionS:0);
  h.put("home_service",HomeKeyService.current!=null);
  String acc=android.provider.Settings.Secure.getString(app.getContentResolver(),"enabled_accessibility_services");
  h.put("voice_service",TvPresencePolicy.serviceEnabled(acc,pkg,"VoiceKeyService"));
  String dream=android.provider.Settings.Secure.getString(app.getContentResolver(),"screensaver_components");
  h.put("dream_ours",dream!=null&&dream.contains(pkg+"/"));
  try{h.put("remote_version",cut(pm.getPackageInfo("local.proskurnin.remote",0).versionName,24));}catch(Exception e){h.put("remote_version","");}
  try{WifiManager wm=(WifiManager)app.getSystemService(Context.WIFI_SERVICE);WifiInfo wi=wm==null?null:wm.getConnectionInfo();
   if(wi!=null&&wi.getNetworkId()!=-1)h.put("wifi_rssi",Math.max(-127,Math.min(0,wi.getRssi())));}catch(Exception e){}
  try{ActivityManager am=(ActivityManager)app.getSystemService(Context.ACTIVITY_SERVICE);ActivityManager.MemoryInfo mi=new ActivityManager.MemoryInfo();am.getMemoryInfo(mi);h.put("mem_free_mb",mi.availMem/1048576);}catch(Exception e){}
  h.put("storage_free_mb",app.getFilesDir().getUsableSpace()/1048576);
  JSONObject api=new JSONObject();long wall=System.currentTimeMillis();
  for(Map.Entry<String,ApiHealth.Entry> e:ApiHealth.snapshot().entrySet()){ApiHealth.Entry v=e.getValue();
   api.put(e.getKey(),new JSONObject().put("ok",v.ok).put("age_s",Math.max(0,(wall-v.at)/1000)).put("code",v.code).put("ms",v.ms));}
  h.put("api",api);
  return new JSONObject().put("event",event).put("seq",seq).put("health",h);
 }
 static String cut(String s,int n){return s==null?"":s.length()>n?s.substring(0,n):s;}
}
