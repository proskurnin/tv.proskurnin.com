package local.proskurnin.preview;

/** Two consecutive router launches; a third request belongs to the completed gesture. */
final class SberHomeRequests {
    private long first = -1, quietUntil = -1;
    boolean fromHome;

    boolean suppressing(long now) { return now <= quietUntil; }

    boolean accept(long now, int interval, boolean alreadyHome) {
        if (now <= quietUntil) return false;
        if (first >= 0 && now - first <= interval) {
            first = -1;
            quietUntil = now + interval;
            return true;
        }
        fromHome = alreadyHome;
        first = now;
        return false;
    }
}
