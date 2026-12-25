package site.referralmarket.fieldplay;

/**
 * Takes this phone's own high chirps out of what it hears, so they are not taken for a noise in the room.
 * Lets through everything below about 15,500 Hz and stops everything from 17,000 up.
 */
final class Hush {
    private static final int RATE = 48000, TAPS = 161, MASK = 255;
    private static final double CUT = 16250;
    private final float[] weights = new float[TAPS], past = new float[MASK + 1];
    private int at;

    Hush() {
        double sum = 0;
        for (int i = 0; i < TAPS; i++) {
            int k = i - TAPS / 2;
            double x = 2 * Math.PI * CUT / RATE * k, ideal = k == 0 ? 2 * CUT / RATE : Math.sin(x) / (Math.PI * k);
            double window = 0.42 - 0.5 * Math.cos(2 * Math.PI * i / (TAPS - 1)) + 0.08 * Math.cos(4 * Math.PI * i / (TAPS - 1));
            weights[i] = (float) (ideal * window);
            sum += weights[i];
        }
        for (int i = 0; i < TAPS; i++) weights[i] /= sum;
    }

    void clean(short[] sound, int count) {
        for (int n = 0; n < count; n++) {
            past[at & MASK] = sound[n];
            float out = 0;
            for (int i = 0; i < TAPS; i++) out += weights[i] * past[(at - i) & MASK];
            at++;
            sound[n] = (short) Math.max(-32768, Math.min(32767, Math.round(out)));
        }
    }
}
