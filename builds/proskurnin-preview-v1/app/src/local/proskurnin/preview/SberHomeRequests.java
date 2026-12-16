package local.proskurnin.preview;

/** Two consecutive router launches; a third request belongs to the completed gesture. */
final class SberHomeRequests {
    private long first = -1, quietUntil = -1;
    boolean fromHome;

    boolean suppressing(long now) { return now <= quietUntil; }

    // Older routers have no timestamp. Both components use the same uptime clock.
    static long requestTime(long stamp, long delivered) {
        return stamp >= 0 && stamp <= delivered ? stamp : delivered;
    }

    boolean accept(long now, int interval, boolean alreadyHome, boolean serviceConnected) {
        if (serviceConnected) {
            first = quietUntil = -1;
            return false;
        }
        if (now <= quietUntil) return false;
        if (first >= 0 && now > first && now - first <= interval) {
            first = -1;
            quietUntil = now + interval;
            return true;
        }
        fromHome = alreadyHome;
        first = now;
        return false;
    }
}
