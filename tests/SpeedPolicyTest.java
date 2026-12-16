package local.proskurnin.preview;

public final class SpeedPolicyTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        SpeedPolicy p = new SpeedPolicy();
        check(!p.focus(true, 0) && p.begin(0, true, false) < 0, "offline");
        check(p.changeNetwork("wifi") && p.focus(true, 10), "Wi-Fi connected");
        check(p.delay(10, false) == 900, "dwell");
        p.focus(false, 100);
        check(p.begin(910, false, false) < 0, "left before dwell");
        p.focus(true, 1000);
        int first = p.begin(1900, false, false);
        check(first > 0 && p.begin(2000, true, false) < 0, "no parallel force");
        p.focus(false, 2200);
        p.focus(true, 2300);
        check(p.delay(2300, false) == 2900, "cancel only delays three seconds");
        check(p.begin(5199, false, false) < 0, "cancel boundary");
        int second = p.begin(5200, false, false);
        check(second > first && !p.finish(first, 5400, true), "stale callback");
        check(p.finish(second, 5500, true), "success");
        check(p.fresh("wifi", 5500, 1805499, 12), "cached for 30 min");
        check(!p.fresh("wifi", 5500, 1805500, 12), "expired");
        check(!p.fresh("wifi", 5500, 5400, 12), "clock rollback");
        check(!p.fresh("wifi", 5500, 5600, Double.NaN), "bad value");
        check(p.delay(5600, true) < 0 && p.begin(5600, false, true) < 0, "skip fresh");
        int manual = p.begin(5600, true, true);
        check(manual > 0 && p.finish(manual, 6000, false), "force bypasses cache");
        check(p.takeRetry() && !p.takeRetry(), "one timer");
        check(p.begin(65999, false, true) < 0, "error cooldown");
        int retry = p.begin(66000, false, true);
        check(retry > 0 && p.finish(retry, 67000, false) && !p.takeRetry(), "no retry loop");
        check(!p.changeNetwork("wifi"), "same network keeps cooldown");
        check(p.changeNetwork("lan") && p.focus(true, 67010), "LAN resets cooldown");
        check(!p.fresh("wifi", 5500, 67010, 12), "Wi-Fi result not shown on LAN");
        int lan = p.begin(67910, false, false);
        check(lan > 0 && p.changeNetwork("vpn"), "change during download");
        p.focus(true, 68000);
        int vpn = p.begin(68900, false, false);
        check(!p.finish(lan, 69000, true) && p.finish(vpn, 69100, false), "only matching result");
        p.focus(false, 70000);
        check(!p.takeRetry() && p.begin(130000, false, false) < 0, "pause cancels retry");
        check(p.focus(true, 130001) && p.begin(131000, false, false) > 0, "resume after failure");
        p.changeNetwork("");
        check(!p.focus(true, 132000) && p.begin(133000, true, false) < 0, "disconnect");
    }
}
