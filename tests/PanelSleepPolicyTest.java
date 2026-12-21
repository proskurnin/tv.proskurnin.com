package local.proskurnin.preview;

public final class PanelSleepPolicyTest {
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] argv) {
        check(PanelSleepPolicy.blockKey(true, false, false));
        check(!PanelSleepPolicy.blockKey(true, true, false));
        check(!PanelSleepPolicy.blockKey(true, false, true));
        check(!PanelSleepPolicy.blockKey(false, false, false));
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
