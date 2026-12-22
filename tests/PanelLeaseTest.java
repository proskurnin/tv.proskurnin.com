package local.proskurnin.ninopanel;

import java.io.File;
import java.nio.file.Files;

public final class PanelLeaseTest {
    private static void check(boolean value) { if (!value) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("nino-lease").toFile();
        PanelLease active = new PanelLease(dir);
        check(!active.owned() && !active.renew(1, 30001));
        check(active.begin(30000) && active.owned());
        check(!active.begin(30001));
        check(active.renew(10000, 40000));
        check(!active.expired(30000));
        check(active.expired(40000) && !active.renew(40000, 70000));
        check(active.clear() && !active.owned());
        check(active.begin(80000));
        PanelLease restarted = new PanelLease(dir);
        check(restarted.owned() && restarted.expired(50001));
        check(!restarted.begin(80001) && !restarted.renew(50002, 80002));
        check(restarted.clear() && restarted.clear() && !active.owned());
        check(dir.delete());
        check(!new PanelLease(dir).begin(1000));
        System.out.println("PanelLeaseTest OK");
    }
}
