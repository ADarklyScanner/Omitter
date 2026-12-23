package site.referralmarket.liminalmap;

/**
 * Magnetic readings with one correction for the whole walk. Android works out the phone's own magnetism as it goes and
 * takes it off, and when it changes its mind, say after touching a steel door frame, everything after that jumps.
 */
final class Steady {
    private float[] held;
    private boolean settled;
    private final float[] told = {0, 0, 0};
    boolean news; // Android just changed its mind by a lot

    /** raw holds the bare reading, then what Android would take off it. trust is Android's own word for how good that is, 0 to 3. */
    float[] take(float[] raw, int trust) {
        if (trust == 0) settled = false; // worthless, so whatever comes next is better
        if (held == null || !settled) held = new float[]{raw[3], raw[4], raw[5]};
        if (trust >= 2) settled = true;
        double moved = 0;
        for (int i = 0; i < 3; i++) moved += (raw[3 + i] - told[i]) * (raw[3 + i] - told[i]);
        news = moved > 9;
        if (news) System.arraycopy(raw, 3, told, 0, 3);
        return new float[]{raw[0] - held[0], raw[1] - held[1], raw[2] - held[2]};
    }
}
