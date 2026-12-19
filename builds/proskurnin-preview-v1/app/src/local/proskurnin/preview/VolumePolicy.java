package local.proskurnin.preview;

/** Indices are device-local. Zero and mute always take priority. */
final class VolumePolicy {
    static boolean supported(String pkg) {
        return "com.google.android.youtube.tv".equals(pkg) || CinemaPackages.known(pkg);
    }
    static int next(int actual, int expected, int target, int max, boolean muted) {
        if (muted || actual <= 0 || actual != expected || target <= 0 || target > max
                || actual == target || max != 100) return actual;
        // Attenuate before the first loud frame. Raise at most one step per tick.
        return Math.min(target, actual + 1);
    }
}
