package local.proskurnin.preview;

/** Indices are device-local. Zero and mute always take priority. */
final class VolumePolicy {
    static boolean supported(String pkg) {
        return "com.google.android.youtube.tv".equals(pkg) || CinemaPackages.known(pkg);
    }
    static boolean night(int hour, int start, int end) {
        if (hour < 0 || hour >= 24 || start < 0 || start >= 24 || end < 0 || end >= 24) return false;
        return start < end ? hour >= start && hour < end : start > end && (hour >= start || hour < end);
    }
    static int bound(int value) { return value > 0 && value <= 100 ? value : 100; }
    static int limit(int always, int nightLevel, int wake, boolean atNight, boolean waking) {
        int cap = bound(always);
        if (atNight) cap = Math.min(cap, bound(nightLevel));
        if (waking) cap = Math.min(cap, bound(wake));
        return cap;
    }
    static int reduced(int now, int cap, boolean muted) {
        return muted || now <= 0 || now > 100 ? now : Math.min(now, bound(cap));
    }
    static boolean remember(int value, int cap, boolean muted) {
        return !muted && value>0 && value<=100 && (cap==100 || value<cap);
    }
    static int next(int actual, int expected, int target, int max, boolean muted) {
        if (muted || actual <= 0 || actual != expected || target <= 0 || target > max
                || actual == target || max != 100) return actual;
        // Attenuate before the first loud frame. Raise at most one step per tick.
        return Math.min(target, actual + 1);
    }
}
