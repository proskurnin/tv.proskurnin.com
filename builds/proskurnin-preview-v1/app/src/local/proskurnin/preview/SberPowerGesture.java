package local.proskurnin.preview;

/** One physical button, same-device down/up, no action from a stray release. */
final class SberPowerGesture {
    enum Action { NONE, WAKE, STANDBY, SYSTEM_SLEEP, MENU }
    static final long HOLD_MS = 650;
    private int device = -1;
    private long start = -1;
    private boolean woke, fired;

    static boolean source(String configured, String name, int vendor, int product, int scan) {
        if (scan != 116) return false;
        if ("bluetooth".equals(configured)) {
            return "4B10".equals(name) && vendor == 0x7545 && product == 0x0198;
        }
        return "infrared".equals(configured) && "MStar Smart TV IR Receiver".equals(name)
                && vendor == 0x3697 && product == 1;
    }

    void clear() {
        device = -1;
        start = -1;
        fired = woke = false;
    }

    Action down(int id, long stamp, boolean panel) {
        if (id < 0 || stamp < 0 || (id == device && stamp == start)) return Action.NONE;
        clear();
        device = id;
        start = stamp;
        woke = panel;
        return panel ? Action.WAKE : Action.NONE;
    }

    boolean waiting() { return device >= 0 && !fired; }

    Action hold(int id, long stamp, long now) {
        return finish(id, stamp, now, false, false, false);
    }

    Action finish(int id, long stamp, long now, boolean release, boolean cancelled, boolean enabled) {
        if (start < 0 || id != device || stamp != start) return Action.NONE;
        if (cancelled || now < start || now - start > 10000) {
            clear();
            return Action.NONE;
        }
        Action result = Action.NONE;
        if (!fired && now - start >= HOLD_MS) {
            fired = true;
            result = Action.MENU;
        } else if (release && !fired && !woke) {
            result = enabled ? Action.STANDBY : Action.SYSTEM_SLEEP;
        }
        if (release) clear();
        return result;
    }
}
