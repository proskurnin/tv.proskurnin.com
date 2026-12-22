package local.proskurnin.ninopanel;

import java.io.File;
import java.io.IOException;

/** Main looper only. The marker survives process death. AlarmManager owns the deadline. */
final class PanelLease {
    private long until;
    private final File marker;

    PanelLease(File directory) {
        marker = new File(directory, "panel-held");
    }
    boolean owned() { return marker.isFile(); }
    boolean expired(long now) { return now >= until; }
    boolean begin(long deadline) {
        try {
            if (!marker.createNewFile()) return false;
            until = deadline;
            return true;
        } catch (IOException unavailable) { return false; }
    }
    boolean renew(long now, long deadline) {
        if (expired(now) || !owned()) return false;
        until = deadline;
        return true;
    }
    boolean clear() {
        until = 0;
        return !owned() || marker.delete();
    }
}
