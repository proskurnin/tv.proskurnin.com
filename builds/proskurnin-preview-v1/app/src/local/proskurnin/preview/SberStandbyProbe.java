package local.proskurnin.preview;

import android.app.*;
import android.content.*;
import android.os.*;
import android.provider.Settings;
import android.util.Log;
import java.io.PrintWriter;
import java.net.NetworkInterface;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** A private, read-only probe. No power commands and no network requests. */
public final class SberStandbyProbe extends BroadcastReceiver {
 private static final ExecutorService worker=Executors.newSingleThreadExecutor();
 private static final String HISTORY="history";
 static SharedPreferences prefs(Context c){
  return c.getSharedPreferences("sber_standby",Context.MODE_PRIVATE);
 }
 static int boot(Context c){
  return Settings.Global.getInt(c.getContentResolver(),Settings.Global.BOOT_COUNT,-1);
 }

 static void record(Context c,String event){
  Context app=c.getApplicationContext();
  long wall=System.currentTimeMillis(),now=SystemClock.elapsedRealtime(),up=SystemClock.uptimeMillis();
  worker.execute(()->{
   int index=-1;
   try{
    NetworkInterface net=NetworkInterface.getByName("wlan0");
    if(net!=null)index=net.getIndex();
   }catch(Exception ignored){}
   String row=wall+" "+event+" elapsed="+now+" uptime="+up+" ifindex="+index;
   Log.i(SberStandbyNet.TAG,row);
   SharedPreferences p=prefs(app);
   String log=p.getString(HISTORY,"")+row+"\n";
   if(log.length()>4096)log=log.substring(log.indexOf('\n',log.length()-4096)+1);
   p.edit().putString(HISTORY,log).commit();
  });
 }
 static void dump(Context c,PrintWriter out){
  out.println("Sber standby diagnostic history (time in ms)");
  out.print(prefs(c).getString(HISTORY,""));
 }

 private static PendingIntent intent(Context c,long seq){
  Intent i=new Intent(c,SberStandbyProbe.class).setAction("local.proskurnin.preview.STANDBY_CHECK."+seq);
  return PendingIntent.getBroadcast(c,0,i.putExtra("seq",seq),PendingIntent.FLAG_IMMUTABLE);
 }

 static void schedule(Context c,long seq,long start){
  // This diagnostic must not bring a TV out of deep sleep.
  c.getSystemService(AlarmManager.class).setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME,
    start+SberStandbyNetPolicy.PROBE_MS,intent(c,seq));
 }
 static void cancel(Context c,long seq){
  c.getSystemService(AlarmManager.class).cancel(intent(c,seq));
 }
 static void clearStale(Context c){
  SharedPreferences p=prefs(c);
  long seq=p.getLong("active",0);
  if(seq<=0)return;
  p.edit().remove("active").apply();
  try{cancel(c,seq);}catch(RuntimeException ignored){}
  record(c,"abandoned session="+seq);
 }

 @Override public void onReceive(Context c,Intent i){
  if(!SberStandbyNet.enabled(c))return;
  SharedPreferences p=prefs(c);
  long seq=i.getLongExtra("seq",0),start=p.getLong("start",0),now=SystemClock.elapsedRealtime();
  boolean interactive=c.getSystemService(PowerManager.class).isInteractive();
  if(!SberStandbyNetPolicy.validSession(boot(c),p.getInt("boot",-1),start,now)
     ||!SberStandbyNetPolicy.due(true,interactive,p.getLong("active",0),seq,start,now,SberStandbyNetPolicy.PROBE_MS))return;
  SberStandbyService.probe(c,seq);
 }
}
