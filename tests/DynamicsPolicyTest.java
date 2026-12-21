package local.proskurnin.preview;

import static local.proskurnin.preview.DynamicsPolicy.*;

public class DynamicsPolicyTest {
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    // Steady state outside the soft knee. Does not model the Android engine.
    static float level(float db) {
        return db + GAIN - Math.max(0f, db-THRESHOLD)*(1f-1f/RATIO);
    }
    public static void main(String[] args) {
        String fw="TVOS-04.16.031.01.12";
        check(allowed(true,28,fw));
        check(!allowed(false,28,fw) && !allowed(true,29,fw) && !allowed(true,28,"5925"));
        for(int n=0;n<16;n++)
            check(run((n&1)>0,(n&2)>0,(n&4)>0,(n&8)>0)==(n==15));
        check(TRIAL_MS==30000 && ATTACK>0 && RELEASE>ATTACK && PEAK<0);
        check(level(-36)==-34 && level(-6)==-12 && level(0)<PEAK);
        check(level(-6)-level(-36)<30);
        System.out.println("DynamicsPolicy OK");
    }
}
