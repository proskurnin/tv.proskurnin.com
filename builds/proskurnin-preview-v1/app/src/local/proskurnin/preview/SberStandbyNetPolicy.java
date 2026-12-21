package local.proskurnin.preview;

/**
 * Sber standby network experiment (2026-12-19). Pure decision logic, no Android types.
 *
 * Sber (MStar STR + USB Realtek RTL8822CU) loses Wi-Fi in every sleep: the driver unloads in
 * rtw_suspend_normal and the USB port fails to resume, so wake costs ~10 s before the first
 * packet. Test whether a partial wake lock prevents STR and preserves the association. Kill switch without a rebuild:
 *   adb shell settings put global proskurnin_standby_keep_wifi 0   (only explicit 1 enables the experiment)
 */
final class SberStandbyNetPolicy {
 static final String GLOBAL_KEY="proskurnin_standby_keep_wifi";
 /** Upper bound for one hold: a forgotten lock must not keep the TV awake for days. */
 static final long MAX_HOLD_MS=18L*60*60*1000;
 static final int DEFAULT=0;
 static final long PROBE_MS=120000L;
 static final long MAX_LATE_MS=120000L;

 static long suspended(long elapsed,long uptime){
  return Math.max(0,elapsed-uptime);
 }

 static boolean validSession(int boot,int savedBoot,long start,long now){
  return boot>=0&&boot==savedBoot&&start>0&&start<=now&&now-start<MAX_HOLD_MS;
 }

 static boolean due(boolean enabled,boolean interactive,long active,long alarm,long start,long now,long delay){
  if(!enabled||interactive||active<=0||active!=alarm||delay<=0||start<=0||now<start)return false;
  long age=now-start;
  return age>=delay&&age-delay<MAX_LATE_MS;
 }
 boolean held;

 /** Only the exact Sber hardware (same rule as SberWakePolicy), only when not switched off. */
 static boolean enabled(boolean supported,int globalValue){return supported&&globalValue==1;}

 /** Screen went off: true = acquire the locks now. */
 boolean screenOff(boolean enabled){
  if(!enabled||held)return false;
  held=true;return true;
 }

 /** Screen came on (or service closes): true = release the locks now. */
 boolean screenOn(){
  if(!held)return false;
  held=false;return true;
 }
}
