package local.proskurnin.preview;

import static local.proskurnin.preview.HomeGesture.Action.*;

public final class HomeGestureTest {
    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        HomeGesture keys = new HomeGesture();
        int interval = 350;
        keys.down(1, 100);
        check(keys.up(1, 100, 210, false, interval) == NONE, "short waits");
        check(keys.timeout(560) == NONE && keys.timeout(561) == HOME, "single deadline");
        check(keys.timeout(600) == NONE, "single once");
        keys.down(1, 800);
        keys.up(1, 800, 900, false, interval);
        keys.down(1, 1249);
        check(keys.timeout(1250) == NONE, "second DOWN cancels single");
        check(keys.up(1, 1249, 1400, false, interval) == SWITCHER, "double");
        keys.down(1, 1450);
        check(keys.up(1, 1450, 1500, false, interval) == NONE && keys.timeout(1900) == NONE, "triple");
        keys.down(1, 2000);
        check(keys.repeat(1, 2000, 2649) == NONE && keys.repeat(1, 2000, 2650) == GOOGLE, "hold threshold");
        check(keys.repeat(1, 2000, 2700) == NONE, "hold repeat once");
        check(keys.up(1, 2000, 2750, false, interval) == NONE, "hold once");
        keys.down(1, 3000);
        keys.up(1, 3000, 3070, false, interval);
        keys.down(1, 3150);
        check(keys.up(1, 3150, 3850, false, interval) == GOOGLE && keys.timeout(4000) == NONE, "second held");
        keys.down(1, 4100);
        keys.up(1, 4100, 4200, true, interval);
        check(keys.timeout(5000) == NONE, "canceled UP");
        keys.down(1, 5100);
        keys.up(1, 5100, 5200, false, interval);
        check(keys.down(1, 5600) == HOME, "expired single with delayed handler");
        keys.reset();
        check(keys.up(1, 5600, 5700, false, interval) == NONE && keys.timeout(6500) == NONE, "reconnect");
        keys.down(1, 7000);
        keys.up(1, 7000, 7100, false, interval);
        check(keys.down(2, 7200) == HOME, "two remotes do not form a double");
        keys.reset();
        keys.down(1, 8000);
        keys.down(1, 9000);
        check(keys.up(1, 8000, 9020, false, interval) == NONE, "stale UP cannot release new press");
        keys.up(1, 9000, 9100, false, interval);
        check(keys.timeout(9451) == HOME, "new press recovers after missing UP");
        keys.down(1, 10000);
        check(keys.timeout(11000) == NONE, "lost UP cannot launch Google");
        check(keys.up(1, 10000, 10100, false, interval) == NONE && keys.timeout(11000) == HOME,
                "late delivery uses event duration");
        for (int boundary : new int[]{250, 500}) {
            keys.reset();
            keys.down(1, 100);
            keys.up(1, 100, 200, false, boundary);
            check(keys.timeout(200 + boundary) == NONE, "single cannot win at inclusive boundary");
            keys.down(1, 200 + boundary);
            check(keys.up(1, 200 + boundary, 300 + boundary, false, boundary) == SWITCHER,
                    "inclusive second press boundary");
            keys.down(1, 330 + boundary);
            check(keys.repeat(1, 330 + boundary, 1000 + boundary) == GOOGLE
                    && keys.up(1, 330 + boundary, 1100 + boundary, false, boundary) == NONE,
                    "third press may be held");
            keys.reset();
            keys.down(1, 100);
            keys.up(1, 100, 200, false, boundary);
            check(keys.down(1, 201 + boundary) == HOME, "one millisecond outside double window");
        }
        check(TaskFocus.initial(false, null, "okko", 2) == 0, "unknown source in local history");
        check(TaskFocus.initial(false, "youtube", "youtube", 2) == 1, "switch to previous app");
        check(TaskFocus.initial(true, "youtube", "youtube", 2) == 0, "from launcher");
        check(TaskFocus.initial(false, "youtube", "okko", 2) == 0, "unlisted source");
        check(TaskFocus.initial(false, "youtube", "youtube", 1) == 0, "one app");
        SberHomeRequests router = new SberHomeRequests();
        check(!router.accept(100, interval, false, false), "first router request");
        check(router.accept(350, interval, true, false) && !router.fromHome, "origin before first HOME");
        check(!router.accept(600, interval, true, false) && router.suppressing(600), "third router request");
        check(!router.accept(1300, interval, true, false) && !router.suppressing(1300), "fresh gesture");
        check(router.accept(1600, interval, true, false) && router.fromHome, "from launcher");
        router = new SberHomeRequests();
        router.accept(SberHomeRequests.requestTime(1000, 1210), interval, false, false);
        check(router.accept(SberHomeRequests.requestTime(1200, 1800), interval, true, false),
                "delivery delays do not split fast router requests");
        router.accept(SberHomeRequests.requestTime(2200, 3100), interval, false, false);
        check(!router.accept(SberHomeRequests.requestTime(2950, 3101), interval, true, false),
                "batched deliveries do not combine separate presses");
        check(!router.accept(3000, interval, true, true), "physical service owns gesture");
        check(!router.accept(3050, interval, true, false), "no half gesture survives service handoff");
        check(SberHomeRequests.requestTime(-1, 4500) == 4500, "legacy router");

    }
}
