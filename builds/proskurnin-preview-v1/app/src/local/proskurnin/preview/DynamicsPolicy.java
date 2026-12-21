package local.proskurnin.preview;

/** Stereo mixer profile. Times in ms, levels in dBFS, gain in dB. */
final class DynamicsPolicy {
    static final float THRESHOLD=-22f, RATIO=2f, GAIN=2f, KNEE=6f;
    static final float ATTACK=12f, RELEASE=260f, PEAK=-3f;
    static final long TRIAL_MS=30000;
    static boolean allowed(boolean standardSber, int sdk, String firmware) {
        return standardSber && sdk==28 && "TVOS-04.16.031.01.12".equals(firmware);
    }
    static boolean run(boolean selected, boolean interactive, boolean panelOn, boolean speakers) {
        return selected && interactive && panelOn && speakers;
    }
}
