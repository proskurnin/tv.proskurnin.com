package local.proskurnin.preview;

/** Deadline belongs to a single visible activity. Never reconstruct it after process death. */
public final class PanelSleepPolicy {
    static final int[] MINUTES = {0, 2, 5, 30, 60, 1440, 4320, 10080};
    static boolean blockKey(boolean powerOnly, boolean systemPower, boolean mappedPower) {
        return powerOnly && !systemPower && !mappedPower;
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
