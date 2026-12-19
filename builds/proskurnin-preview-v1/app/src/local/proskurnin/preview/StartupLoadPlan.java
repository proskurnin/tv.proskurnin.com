package local.proskurnin.preview;

/** Main-thread schedule. Slot zero is local artwork, 1..3 are network widgets. */
final class StartupLoadPlan {
 static final long COLD_BOOT_WINDOW_MS=180_000L;
 private final long[] deadlines=new long[4];
 private final int[] failures=new int[4];
 private String network="";
 static long[] delays(long uptimeMs){
  return uptimeMs<COLD_BOOT_WINDOW_MS ? new long[]{0,25000,40000,55000}
                                      : new long[]{0,6000,14000,22000};
 }
 boolean change(String validated,long now){
  if(network.equals(validated))return false;
  network=validated;
  long[] delay=delays(now);
  for(int i=1;i<4;i++)deadlines[i]=now+delay[i];
  return true;
 }
 boolean due(int slot,long now){return !network.isEmpty()&&now>=deadlines[slot];}
 boolean confirmDue(int slot,long now,Runnable refreshNetwork){
  if(!due(slot,now))return false;
  refreshNetwork.run(); // change() invalidates the old deadlines on loss or replacement.
  return due(slot,now);
 }
 long waitMs(int slot,long now){return Math.max(0,deadlines[slot]-now);}
 boolean retrying(int slot){return failures[slot]!=0;}
 boolean finish(int slot,boolean success,long now){
  if(success||failures[slot]>=2){failures[slot]=0;return false;}
  long delay=++failures[slot]==1?12000:35000;
  deadlines[slot]=Math.max(deadlines[slot],now+delay+slot*1000L);
  return !network.isEmpty();
 }
}
