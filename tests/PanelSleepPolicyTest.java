package local.proskurnin.preview;

public final class PanelSleepPolicyTest {
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] argv) {
        check(PanelSleepPolicy.blockKey(true, false, false));
        check(!PanelSleepPolicy.blockKey(true, true, false));
        check(!PanelSleepPolicy.blockKey(true, false, true));
        check(!PanelSleepPolicy.blockKey(false, false, false));
        check(PanelSleepPolicy.firmwareDelay(100,0,800)==100);
        check(PanelSleepPolicy.firmwareDelay(100,99,800)==100);
        check(PanelSleepPolicy.firmwareDelay(100,3232,3300)==132);
        check(PanelSleepPolicy.firmwareDelay(100,3232,3432)==0);
        check(PanelSleepPolicy.firmwareDelay(100,0,4600)==0);
        check(PanelSleepPolicy.firmwareDelay(100,0,5600)==-1);
        check(!PanelSleepPolicy.waitForPause(-1));
        check(PanelSleepPolicy.waitForPause(0));
        check(PanelSleepPolicy.waitForPause(799));
        check(!PanelSleepPolicy.waitForPause(800));
        check(PanelSleepPolicy.powerSleep(10000,10400,700));
        check(!PanelSleepPolicy.powerSleep(0,100,10));
        check(!PanelSleepPolicy.powerSleep(999,3500,10));
        check(!PanelSleepPolicy.powerSleep(10001,10000,1));
        check(PanelSleepPolicy.powerSleep(10000,10001,3400));
        check(PanelSleepPolicy.powerSleep(10000,10001,4999));
        check(!PanelSleepPolicy.powerSleep(10000,10001,5000));
        check(!PanelSleepPolicy.powerSleep(10000,12501,3400));
        check(!PanelSleepPolicy.powerSleep(0,10001,3400));
        check(PanelSleepPolicy.powerWindow(100,100,3599,false));
        check(!PanelSleepPolicy.powerWindow(100,100,3600,false));
        check(!PanelSleepPolicy.powerWindow(100,101,200,false));
        check(!PanelSleepPolicy.powerWindow(100,100,110,true));
        check(!PanelSleepPolicy.powerWindow(100,100,99,false));
        check(PanelSleepPolicy.panelDelay(100,0,200)==-1);
        check(PanelSleepPolicy.panelDelay(100,650,800)>0);
        check(PanelSleepPolicy.panelDelay(100,650,1350)==0);
        check(PanelSleepPolicy.panelDelay(100,650,3600)==-1);
        check(PanelSleepPolicy.panelDelay(100,300,300)==700);
        check(PanelSleepPolicy.panelDelay(100,300,999)==1);
        check(PanelSleepPolicy.panelDelay(100,300,1000)==0);
        check(PanelSleepPolicy.panelDelay(100,0,3600)==-1);
        check(PanelSleepPolicy.panelDelay(100,99,200)==-1);
        for(int normal:new int[]{0,30,60,1440,4320,10080}){
            check(PanelSleepPolicy.ninoPeriod(normal,0)==normal);
            for(int once:new int[]{2,5}){
                int active=PanelSleepPolicy.ninoPeriod(normal,once);
                check(active==once);
                check(PanelSleepPolicy.deadline(100,active)==100+once*60000L);
                check(PanelSleepPolicy.ninoPeriod(normal,0)==normal);
            }
        }
        check(PanelSleepPolicy.ninoPeriod(2,0)==0);
        check(PanelSleepPolicy.ninoPeriod(4320,3)==4320);
        long start = 1234567;
        for (int invalid : new int[]{0, -1, 1, 4, 1439, Integer.MAX_VALUE})
            check(PanelSleepPolicy.deadline(start, invalid) == 0);
        check(PanelSleepPolicy.transferable(start, 0, 0, start+2000000));
        check(!PanelSleepPolicy.resumable(start, 0, start+10, start+1));
        check(!PanelSleepPolicy.resumable(start, 3, 0, start+1));
        check(!PanelSleepPolicy.resumable(start, 5, start+300000, start-1));
        for (int m : new int[]{2,5,30,60,1440,4320,10080}) {
            long d = PanelSleepPolicy.deadline(start, m);
            check(d == start + m * 60000L);
            check(!PanelSleepPolicy.transferable(start,m,d,d-120000));
            if (m>2) check(PanelSleepPolicy.transferable(start,m,d,d-120001));
            check(PanelSleepPolicy.resumable(start,m,d,d-60001));
            check(!PanelSleepPolicy.resumable(start,m,d,d));
            check(!PanelSleepPolicy.resumable(start,m,d+1,start));
            for (int flags = 0; flags < 16; ++flags)
                check(PanelSleepPolicy.due(d,d,d-20000,(flags&1)!=0,(flags&2)!=0,
                        (flags&4)!=0,(flags&8)!=0) == (flags==7));
            for (long t : new long[]{d-1, d+120000, d+86400000})
                check(!PanelSleepPolicy.due(t,d,t,true,true,true,false));
            check(!PanelSleepPolicy.due(d,d,d-35000,true,true,true,false));
            check(!PanelSleepPolicy.due(d,d,d+1,true,true,true,false));
            check(!PanelSleepPolicy.due(d,0,d,true,true,true,false));
        }
        long threeDays=72L*60*60*1000;
        long next=start+threeDays-1;
        check(PanelSleepPolicy.deadline(start,4320)==start+threeDays);
        check(!PanelSleepPolicy.due(start+threeDays,start+threeDays,next,false,true,true,false));
        check(!PanelSleepPolicy.due(start+threeDays,PanelSleepPolicy.deadline(next,4320),next,true,true,true,false));
        check(PanelSleepPolicy.due(next+threeDays,PanelSleepPolicy.deadline(next,4320),next+threeDays-1,true,true,true,false));
        System.out.println("PanelSleepPolicy OK");
    }
}
