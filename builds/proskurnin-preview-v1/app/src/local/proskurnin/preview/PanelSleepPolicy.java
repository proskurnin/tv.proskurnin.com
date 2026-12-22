package local.proskurnin.preview;

/** Deadline belongs to a single visible activity. Never reconstruct it after process death. */
public final class PanelSleepPolicy {
    static final int[] MINUTES = {0, 2, 5, 30, 60, 1440, 4320, 10080};
    static long panelDelay(long started,long screenOn,long now){
        if(now<started || now-started>=3500)return -1;
        if(screenOn==0)return -1;
        if(screenOn<started || screenOn>now)return -1;
        return Math.max(0,700-(now-screenOn));
    }
    static long firmwareDelay(long woke,long signal,long now){
        if(woke<=0 || now<woke || now-woke>=5500)return -1;
        if(signal>=woke && signal<=now)return Math.max(0,200-(now-signal));
        return Math.min(100,Math.max(0,4500-(now-woke)));
    }
    static boolean waitForPause(long elapsed){
        return elapsed>=0 && elapsed<800;
    }
    static boolean powerWindow(long token,long started,long now,boolean accepted){
        return !accepted && token==started && started>0 && now>=started && now-started<3500;
    }
    // Allow a cold provider and Keystore to start, without accepting older events.
    static final int REASON_TIMEOUT_MS=5000;
    static boolean powerSleep(long stamp,long received,long elapsed){
        return stamp>0 && received>=stamp && received-stamp<=2500 && elapsed>=0 && elapsed<REASON_TIMEOUT_MS;
    }
    static boolean blockKey(boolean powerOnly, boolean systemPower, boolean mappedPower) {
        return powerOnly && !systemPower && !mappedPower;
    }

    static boolean testPeriod(int minutes){return minutes==2 || minutes==5;}
    static int ninoPeriod(int normal,int test){
        if(testPeriod(test))return test;
        // Old builds wrote menu-only tests into the permanent timer.
        return !testPeriod(normal) && index(normal)>0 ? normal : 0;
    }
    static int index(int minutes) {
        for (int i = 1; i < MINUTES.length; i++) if (minutes == MINUTES[i]) return i;
        return 0;
    }
    public static long deadline(long start, int minutes) {
        return index(minutes) == 0 ? 0 : start + minutes * 60000L;
    }
    static boolean resumable(long start, int minutes, long deadline, long now) {
        return start > 0 && start <= now && (minutes == 0 || index(minutes) > 0)
                && deadline == deadline(start, minutes) && (deadline == 0 || now < deadline);
    }
    static boolean transferable(long start, int minutes, long deadline, long now) {
        return resumable(start, minutes, deadline, now) && (deadline == 0 || deadline - now > 120000L);
    }
    public static boolean due(long now, long deadline, long lastAck, boolean active,
                       boolean dark, boolean interactive, boolean playing) {
        return active && dark && interactive && !playing && deadline > 0 && now >= deadline
                && now - deadline < 120000 && lastAck > 0 && now >= lastAck && now - lastAck < 35000;
    }
}
