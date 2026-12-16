package local.proskurnin.preview;

/** Pure rules of TvPresence, kept apart for tests (16.12.2026). */
final class TvPresencePolicy {
 static final long BEAT_MS=5*60*1000L;
 static final long RETRY_MS=20000L;
 static final int ON_RETRIES=3;
 private TvPresencePolicy(){}
 /** Only «on» is retried: «off» right before standby has no second chance, «beat» repeats anyway. */
 static boolean retry(String event,int attempt){return "on".equals(event)&&attempt<ON_RETRIES;}
 /** enabled_accessibility_services is «pkg/.Service:pkg/full.Class»; true when this package's service is in it. */
 static boolean serviceEnabled(String list,String pkg,String simpleName){
  if(list==null||pkg==null)return false;
  for(String item:list.split(":")){
   if(!item.startsWith(pkg+"/"))continue;
   String cls=item.substring(pkg.length()+1);
   if(cls.equals("."+simpleName)||cls.endsWith("."+simpleName))return true;
  }
  return false;
 }
}
