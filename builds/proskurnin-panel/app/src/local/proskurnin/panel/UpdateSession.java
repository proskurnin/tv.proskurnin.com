package local.proskurnin.panel;

/** A handoff exists only in the panel process and never survives a reboot. */
final class UpdateSession {
    static final long WINDOW = 60000L;
    final int oldVersion, target, minutes;
    final long start, deadline, prepared;
    private boolean cancelled, offered, claimed;

    UpdateSession(int oldVersion, int target, long start, int minutes, long deadline, long now) {
        this.oldVersion = oldVersion;
        this.target = target;
        this.start = start;
        this.minutes = minutes;
        this.deadline = deadline;
        prepared = now;
    }

    boolean valid(long now) {
        return !cancelled && !claimed && oldVersion >= 122 && target > oldVersion
                && start > 0 && start <= prepared && now >= prepared && now - prepared < WINDOW
                && minutes >= 0 && minutes <= 10080
                && (minutes == 0 ? deadline == 0
                    : deadline == start + 60000L * minutes && deadline - prepared > 120000);
    }

    boolean offer(int version, long now) {
        if (offered || version != target || !valid(now)) return false;
        offered = true;
        return true;
    }

    boolean claim(int version, long now) {
        if (!offered || !valid(now) || version != target) return false;
        claimed = true;
        return true;
    }

    void cancel() { cancelled = true; }
}
