package local.proskurnin.preview;

/** UI-thread scheduling. Only a successful result earns the 30-minute interval. */
final class SpeedPolicy {
    static final long FRESH_MS = 30 * 60_000L;
    static final long CANCEL_MS = 3_000L;
    static final long RETRY_MS = 60_000L;
    static final long DWELL_MS = 900L;
    private String network = "";
    private long retryAt;
    private int generation;
    private boolean focused, busy, retried;

    boolean changeNetwork(String next) {
        if (network.equals(next)) return false;
        network = next;
        retryAt = 0;
        focused = busy = retried = false;
        generation++;
        return true;
    }

    boolean focus(boolean value, long now) {
        value &= !network.isEmpty();
        if (value == focused) return false;
        focused = value;
        retried = false;
        if (!value) {
            if (busy) retryAt = now + CANCEL_MS;
            generation++;
            busy = false;
        }
        return true;
    }

    boolean fresh(String savedNetwork, long savedAt, long wallTime, double value) {
        long age = wallTime - savedAt;
        return !network.isEmpty() && network.equals(savedNetwork) && savedAt > 0
                && age >= 0 && age < FRESH_MS && Double.isFinite(value) && value > 0;
    }

    // Negative means no timer. An interrupted or failed manual refresh may have a cached value.
    long delay(long now, boolean cached) {
        if (!focused || busy || (cached && retryAt == 0)) return -1;
        return Math.max(DWELL_MS, retryAt - now);
    }

    int begin(long now, boolean manual, boolean cached) {
        if (!focused || busy || (!manual && (now < retryAt || (cached && retryAt == 0)))) return -1;
        if (manual) retried = false;
        busy = true;
        retryAt = 0;
        return ++generation;
    }

    boolean finish(int token, long now, boolean success) {
        if (!busy || token != generation) return false;
        busy = false;
        retryAt = success ? 0 : now + RETRY_MS;
        return true;
    }

    boolean takeRetry() {
        if (retried || retryAt == 0 || !focused || busy) return false;
        retried = true;
        return true;
    }
}
