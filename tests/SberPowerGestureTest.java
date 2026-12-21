package local.proskurnin.preview;

import static local.proskurnin.preview.SberPowerGesture.Action.*;

public final class SberPowerGestureTest {
    static void check(boolean value) { if (!value) throw new AssertionError(); }
    public static void main(String[] args) {
        for (String s : new String[]{null,"","infrared","any"})
            check(!SberPowerGesture.source(s,"4B10",0x7545,0x198,116));
        check(SberPowerGesture.source("bluetooth","4B10",0x7545,0x198,116));
        check(!SberPowerGesture.source("bluetooth","4B10",0x7545,0x198,66));
        check(!SberPowerGesture.source("bluetooth","other",0x7545,0x198,116));
        check(!SberPowerGesture.source("bluetooth","4B10",0x7545,0x198,70));
        check(SberPowerGesture.source("infrared","MStar Smart TV IR Receiver",0x3697,1,116));
        check(!SberPowerGesture.source("infrared","MStar Smart TV Keypad",0x3697,2,70));
        SberPowerGesture g = new SberPowerGesture();
        for (boolean enabled : new boolean[]{true,false}) {
            check(g.down(4,100,false)==NONE);
            check(g.finish(4,100,749,true,false,enabled)==(enabled ? STANDBY : SYSTEM_SLEEP));
            check(g.finish(4,100,750,true,false,enabled)==NONE);
            check(g.down(4,800,true)==WAKE);
            check(g.down(4,800,true)==NONE);
            check(g.finish(4,800,950,true,false,enabled)==NONE);
            check(g.down(4,1000,false)==NONE);
            check(g.finish(4,1000,1500,false,false,enabled)==NONE);
            check(g.finish(4,1000,1650,false,false,enabled)==MENU);
            check(g.finish(4,1000,1800,false,false,enabled)==NONE);
            check(g.finish(4,1000,2100,true,false,enabled)==NONE);
            check(g.down(4,2500,true)==WAKE);
            check(g.finish(4,2500,3300,true,false,enabled)==MENU);
        }
        g.down(4,3500,false);
        check(g.waiting() && g.hold(4,3500,4149)==NONE);
        check(g.hold(4,3500,4150)==MENU && !g.waiting());
        check(g.finish(4,3500,4200,true,false,true)==NONE);
        g.down(4,4300,false);
        check(g.finish(4,4300,4400,true,false,true)==STANDBY);
        check(!g.waiting() && g.hold(4,4300,4950)==NONE);
        g.down(4,4500,false);
        check(g.hold(4,4300,4950)==NONE && g.waiting());
        g.clear();
        check(g.hold(4,4500,5150)==NONE);
        g.down(4,4000,false);
        check(g.finish(3,4000,4050,true,false,true)==NONE);
        check(g.finish(4,3900,4100,true,false,true)==NONE);
        check(g.finish(4,4000,4200,true,true,true)==NONE);
        check(g.finish(4,4000,4300,true,false,true)==NONE);
        g.down(4,5000,false);
        g.clear();
        check(g.finish(4,5000,5050,true,false,true)==NONE);
        g.down(4,6000,false);
        check(g.finish(4,6000,18000,true,false,true)==NONE);
        System.out.println("SberPowerGesture OK");
    }
}
