package site.referralmarket.fieldplay;

/** Splits a short piece of sound into its pitches. */
final class Fft {
    static final int SIZE = 2048, RATE = 44100;
    private Fft() { }

    static double hertz(int bin) { return bin * (double) RATE / SIZE; }

    /** Loudness of each pitch in dB, for SIZE samples starting at from. 0 is one step of a 16-bit sample. */
    static float[] loudness(short[] samples, int from) {
        double[] re = new double[SIZE], im = new double[SIZE];
        for (int i = 0; i < SIZE; i++) {
            re[i] = samples[from + i] * (0.5 - 0.5 * Math.cos(2 * Math.PI * i / SIZE)); // fades the edges
        }
        for (int i = 1, j = 0; i < SIZE; i++) {
            int bit = SIZE >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) { double t = re[i]; re[i] = re[j]; re[j] = t; }
        }
        for (int len = 2; len <= SIZE; len <<= 1) {
            double angle = -2 * Math.PI / len;
            for (int k = 0; k < len / 2; k++) {
                double c = Math.cos(angle * k), s = Math.sin(angle * k);
                for (int i = k; i < SIZE; i += len) {
                    int o = i + len / 2;
                    double r = re[o] * c - im[o] * s, m = re[o] * s + im[o] * c;
                    re[o] = re[i] - r; im[o] = im[i] - m;
                    re[i] += r; im[i] += m;
                }
            }
        }
        float[] out = new float[SIZE / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (float) (20 * Math.log10(Math.hypot(re[i], im[i]) * 4 / SIZE + 1));
        }
        return out;
    }

    /** The pitch that clearly stands out, or 0 when nothing does. */
    static double loudest(float[] loudness) {
        int best = 2;
        double sum = 0;
        for (int i = 2; i < loudness.length; i++) { // the first two are rumble and offset
            sum += loudness[i];
            if (loudness[i] > loudness[best]) best = i;
        }
        double usual = sum / (loudness.length - 2);
        return loudness[best] > 15 && loudness[best] > usual + 15 ? hertz(best) : 0;
    }
}
