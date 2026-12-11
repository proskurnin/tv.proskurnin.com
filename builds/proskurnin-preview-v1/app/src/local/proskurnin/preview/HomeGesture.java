package local.proskurnin.preview;

/** A single physical remote owns a gesture until its matching UP. Times use input uptime. */
final class HomeGesture {
    enum Action { NONE, HOME, SWITCHER, GOOGLE }
    static final int DEFAULT_INTERVAL = 350;
    static final int HOLD_MS = 650;
    long singleAt = -1, holdAt = -1;
    private long downAt = -1, quietUntil = -1;
    private int device, pendingDevice;
    private boolean second, consumed;

    Action down(int id, long time, int repeat) {
        if (repeat != 0 || (device == id && time == downAt)) return Action.NONE;
        // Android can drop the old UP when the input device disconnects.
        // Only a new initial DOWN may replace that incomplete press.
        boolean expired = singleAt >= 0 && (time > singleAt || id != pendingDevice);
        second = singleAt >= 0 && !expired;
        consumed = id == pendingDevice && time <= quietUntil;
        singleAt = -1;
        device = id;
        downAt = time;
        holdAt = consumed ? -1 : time + HOLD_MS;
        return expired ? Action.HOME : Action.NONE;
    }

    Action up(int id, long start, long time, boolean canceled, int interval) {
        if (id != device || downAt != start) return Action.NONE;
        boolean held = holdAt >= 0 && time >= holdAt;
        downAt = holdAt = -1;
        if (canceled || consumed) return Action.NONE;
        if (held) return Action.GOOGLE;
        pendingDevice = device;
        if (second) {
            quietUntil = time + interval;
            return Action.SWITCHER;
        }
        singleAt = time + interval;
        return Action.NONE;
    }

    Action timeout(long now) {
        if (holdAt >= 0 && now >= holdAt) {
            consumed = true;
            holdAt = -1;
            return Action.GOOGLE;
        }
        if (singleAt >= 0 && now >= singleAt) {
            singleAt = -1;
            return Action.HOME;
        }
        return Action.NONE;
    }

    void reset() {
        downAt = holdAt = singleAt = quietUntil = -1;
        second = consumed = false;
    }
}
