package local.proskurnin.preview;

import static local.proskurnin.preview.HomeGesture.Action.*;

public final class HomeGestureTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        HomeGesture keys = new HomeGesture();
        int interval = 350;
        keys.down(1, 100, 0);
        check(keys.up(1, 100, 210, false, interval) == NONE, "short waits");
        check(keys.timeout(559) == NONE && keys.timeout(560) == HOME, "single deadline");
        check(keys.timeout(600) == NONE, "single once");
        keys.down(1, 800, 0);
        keys.up(1, 800, 900, false, interval);
        keys.down(1, 1249, 0);
        check(keys.timeout(1250) == NONE, "second DOWN cancels single");
        check(keys.up(1, 1249, 1400, false, interval) == SWITCHER, "double");
        keys.down(1, 1450, 0);
        check(keys.up(1, 1450, 1500, false, interval) == NONE && keys.timeout(1900) == NONE, "triple");
        keys.down(1, 2000, 0);
        keys.down(1, 2000, 1);
        check(keys.timeout(2649) == NONE && keys.timeout(2650) == GOOGLE, "hold threshold");
        check(keys.up(1, 2000, 2750, false, interval) == NONE, "hold once");
        keys.down(1, 3000, 0);
        keys.up(1, 3000, 3070, false, interval);
        keys.down(1, 3150, 0);
        check(keys.up(1, 3150, 3850, false, interval) == GOOGLE && keys.timeout(4000) == NONE, "second held");
        keys.down(1, 4100, 0);
        keys.up(1, 4100, 4200, true, interval);
        check(keys.timeout(5000) == NONE, "canceled UP");
        keys.down(1, 5100, 0);
        keys.up(1, 5100, 5200, false, interval);
        check(keys.down(1, 5600, 0) == HOME, "expired single with delayed handler");
        keys.reset();
        check(keys.up(1, 5600, 5700, false, interval) == NONE && keys.timeout(6500) == NONE, "reconnect");
        keys.down(1, 7000, 0);
        keys.up(1, 7000, 7100, false, interval);
        check(keys.down(2, 7200, 0) == HOME, "two remotes do not form a double");
        keys.reset();
        keys.down(1, 8000, 0);
        keys.down(1, 9000, 0);
        check(keys.up(1, 8000, 9020, false, interval) == NONE, "stale UP cannot release new press");
        keys.up(1, 9000, 9100, false, interval);
        check(keys.timeout(9450) == HOME, "new press recovers after missing UP");
        SberHomeRequests router = new SberHomeRequests();
        check(!router.accept(100, interval, false), "first router request");
        check(router.accept(350, interval, true) && !router.fromHome, "origin before first HOME");
        check(!router.accept(600, interval, true) && router.suppressing(600), "third router request");
        check(!router.accept(1300, interval, true) && !router.suppressing(1300), "fresh gesture");
        check(router.accept(1600, interval, true) && router.fromHome, "from launcher");
    }
}
