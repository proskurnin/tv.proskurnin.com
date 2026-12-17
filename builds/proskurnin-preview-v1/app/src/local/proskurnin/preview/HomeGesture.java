package local.proskurnin.preview;

/** A single physical remote owns a gesture until its matching UP. Times use input uptime. */
final class HomeGesture {
    enum Action { NONE, HOME, SWITCHER, GOOGLE }
    static final int DEFAULT_INTERVAL = 350;
    static final int HOLD_MS = 650;
    long singleAt = -1;
    private long downAt = -1, quietUntil = -1;
    private int device, pendingDevice;
    private boolean second, suppressShort, held;

    Action down(int id, long time) {
        if (device == id && time == downAt) return Action.NONE;
        // Android can drop the old UP when the input device disconnects.
        // Only a new initial DOWN may replace that incomplete press.
        boolean expired = singleAt >= 0 && (time > singleAt || id != pendingDevice);
        second = singleAt >= 0 && !expired;
        suppressShort = id == pendingDevice && time <= quietUntil;
        held = false;
        singleAt = -1;
        device = id;
        downAt = time;
        return expired ? Action.HOME : Action.NONE;
    }

    // Only timestamped input from this press can confirm a hold. A stalled
    // callback queue or a disconnected remote cannot manufacture evidence.
    Action repeat(int id, long start, long time) {
        if (id != device || start != downAt || held || time - start < HOLD_MS) return Action.NONE;
        held = true;
        return Action.GOOGLE;
    }

    Action up(int id, long start, long time, boolean canceled, int interval) {
        if (id != device || downAt != start) return Action.NONE;
        downAt = -1;
        if (canceled || held) return Action.NONE;
        if (time - start >= HOLD_MS) return Action.GOOGLE;
        if (suppressShort) return Action.NONE;
        pendingDevice = device;
        if (second) {
            quietUntil = time + interval;
            return Action.SWITCHER;
        }
        singleAt = time + interval;
        return Action.NONE;
    }

    Action timeout(long now) {
        if (singleAt >= 0 && now > singleAt) {
            singleAt = -1;
            return Action.HOME;
        }
        return Action.NONE;
    }

    void reset() {
        downAt = singleAt = quietUntil = -1;
        second = suppressShort = held = false;
    }
}
