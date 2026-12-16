package local.proskurnin.preview;
import android.app.ActivityManager;
import android.content.*;
import android.content.pm.PackageManager;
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
 private static TvPresence instance;
 final Context app;
 final Handler handler=new Handler(Looper.getMainLooper());
 final ExecutorService net=Executors.newSingleThreadExecutor();
 long screenOnAt=SystemClock.elapsedRealtime();
 long lastSessionS;
 boolean on;
 final Runnable beat=new Runnable(){public void run(){if(!on)return;send("beat",0);handler.postDelayed(this,BEAT_MS);}};
 final BroadcastReceiver screen=new BroadcastReceiver(){public void onReceive(Context c,Intent i){
  if(Intent.ACTION_SCREEN_ON.equals(i.getAction()))screenOn();else if(Intent.ACTION_SCREEN_OFF.equals(i.getAction()))screenOff();}};

 static synchronized void start(Context c){
  if(instance!=null)return;
  try{instance=new TvPresence(c.getApplicationContext());}catch(RuntimeException e){android.util.Log.w("ProskurninPresence","start failed: "+e.getClass().getSimpleName());}
 }
 private TvPresence(Context c){
  app=c;
  IntentFilter f=new IntentFilter(Intent.ACTION_SCREEN_ON);f.addAction(Intent.ACTION_SCREEN_OFF);app.registerReceiver(screen,f);
  PowerManager pm=(PowerManager)app.getSystemService(Context.POWER_SERVICE);
  if(pm==null||pm.isInteractive())screenOn();
 }
 void screenOn(){if(on)return;on=true;screenOnAt=SystemClock.elapsedRealtime();handler.removeCallbacks(beat);send("on",0);handler.postDelayed(beat,BEAT_MS);}
 void screenOff(){if(!on)return;lastSessionS=(SystemClock.elapsedRealtime()-screenOnAt)/1000;on=false;handler.removeCallbacks(beat);send("off",0);}
 void send(final String event,final int attempt){
  net.execute(()->{
   boolean ok=false;
   try{ApiClient.request(app,"device/status",payload(event));ok=true;android.util.Log.i("ProskurninPresence",event+" sent");}
   catch(Exception e){android.util.Log.w("ProskurninPresence",event+" not sent: "+e.getClass().getSimpleName());}
   // Right after wake-up Wi-Fi may still be connecting: retry «on» a few times, the 5-minute beat covers the rest.
   if(!ok&&TvPresencePolicy.retry(event,attempt))handler.postDelayed(()->{if(on)send(event,attempt+1);},TvPresencePolicy.RETRY_MS);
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
