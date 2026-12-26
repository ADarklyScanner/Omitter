package site.referralmarket.liminalmap;

/**
 * Finds the phone's own chirps in what the microphone hears, and how loud things are after each one.
 * The chirp is heard first straight from the speaker, so no other clock is needed.
 */
final class Sonar {
    static final int BINS = 280;
    private static final int STEP = 5, TAIL = BINS * STEP, SLACK = 24;
    private static final double SOUND = 343; // metres a second

    interface Listener {
        /**
         * profile is loudness after the chirp, one byte per step of distance; at is the sample it was heard.
         * quiet is how loud the place was just before, and high the part of that above 18,000 Hz, in dB.
         */
        void ping(long at, double direct, double quiet, double high, byte[] profile);
        /** A stretch in which the phone could not hear itself. */
        void deaf();
        /** The same ping as the other microphone heard it, when there is one. */
        default void ping(long at, double direct, double quiet, double high, byte[] profile, byte[] other) {
            ping(at, direct, quiet, high, profile);
        }
        /** The other phone's chirp, this many samples after ours. */
        default void other(long at, double after) { }
    }

    private final Chirp chirp;
    private final Listener listener;
    private final double[] ring = new double[Chirp.PERIOD * 4];
    private long total, base, expected;
    private boolean locked;
    private double usual;
    private int missed;
    volatile Ranging.Tone answer; // the other phone's chirp, when there is one
    private Ranging.Walk other, otherBehind;
    private Ranging.Tone otherFor;
    private double[] second; // the same sound from the other microphone, when there is one

    private final Ranging.Tone own;

    Sonar(Chirp chirp, Listener listener) { this.chirp = chirp; this.listener = listener; own = Ranging.walkers(chirp); }

    /** How far away something is when its echo lands in this step. */
    static double metres(double bin) { return (bin + 0.5) * STEP / Chirp.RATE * SOUND / 2; }

    static int bin(double metres) { return (int) (metres * 2 / SOUND * Chirp.RATE / STEP); }

    static byte pack(double loudness) {
        return (byte) Math.max(0, Math.min(255, Math.round((20 * Math.log10(loudness + 1e-9) + 100) * 2.5)));
    }

    static double unpack(byte b) { return Math.pow(10, ((b & 255) / 2.5 - 100) / 20); }

    /** Takes every stride-th sample, starting at offset. */
    void feed(short[] samples, int offset, int stride, int frames) { feed(samples, offset, stride, frames, -1); }

    /** behind: where the other microphone's samples start, or -1 when there is only one. */
    void feed(short[] samples, int offset, int stride, int frames, int behind) {
        if (behind >= 0 && second == null) second = new double[ring.length];
        for (int i = 0; i < frames; i++) {
            ring[(int) (total % ring.length)] = samples[offset + i * stride];
            if (behind >= 0) second[(int) (total % ring.length)] = samples[behind + i * stride];
            total++;
            if (total % 480 == 0) work();
        }
    }

    private double at(long sample) { return ring[(int) (sample % ring.length)]; }

    private double behind(long sample) { return second[(int) (sample % second.length)]; }

    private double match(long from) { return match(ring, from); }

    private double match(double[] in, long from) {
        double a = 0, b = 0;
        for (int i = 0; i < Chirp.LENGTH; i++) {
            double v = in[(int) ((from + i) % in.length)];
            a += v * chirp.cos[i];
            b += v * chirp.sin[i];
        }
        return Math.sqrt(a * a + b * b);
    }

    /** The echoes after a chirp as the other microphone heard them, timed from its own hearing of the chirp. */
    private byte[] otherEar(long heard, double direct) {
        long first = heard;
        double most = 0;
        for (long s = Math.max(0, heard - SLACK); s <= heard + SLACK * 3; s++) { // it may be a hand's length further off
            double m = match(second, s);
            if (m > most) { most = m; first = s; }
        }
        if (most < direct * 0.02 || first + TAIL + Chirp.LENGTH > total) return null;
        byte[] profile = new byte[BINS];
        for (int b = 0; b < BINS; b++) {
            double best = 0;
            for (int i = 0; i < STEP; i++) best = Math.max(best, match(second, first + b * STEP + i));
            profile[b] = pack(best / most);
        }
        return profile;
    }

    private double high(long before) {
        if (before < 1300) return 0;
        double sum = 0;
        int n = 240, parts = 4; // short pieces hear 200 Hz either side, so no pitch falls in between
        for (int part = 0; part < parts; part++) {
            long from = before - 1200 + part * n;
            for (int hz = 18200; hz <= 23000; hz += 200) {
                double a = 0, b = 0, turn = 2 * Math.PI * hz / Chirp.RATE;
                for (int i = 0; i < n; i++) {
                    double v = at(from + i) * (0.5 - 0.5 * Math.cos(2 * Math.PI * i / n)); // fades the edges
                    a += v * Math.cos(turn * i);
                    b += v * Math.sin(turn * i);
                }
                sum += (a * a + b * b) * 16 / ((double) n * n) / parts;
            }
        }
        return 10 * Math.log10(sum / 3 + 1);
    }

    private void work() {
        if (total - base > ring.length - 960) { base = total - Chirp.PERIOD * 2L; locked = false; }
        while (true) {
            if (!locked) {
                if (total < base + Chirp.PERIOD + Chirp.LENGTH) return;
                long best = base;
                double most = 0, sum = 0;
                for (long s = base; s < base + Chirp.PERIOD; s++) {
                    double m = match(s);
                    sum += m;
                    if (m > most) { most = m; best = s; }
                }
                if (most < 12 * sum / Chirp.PERIOD || most < 2000) { // nothing sharp enough to be the chirp
                    base += Chirp.PERIOD;
                    listener.deaf();
                    continue;
                }
                locked = true;
                usual = most;
                missed = 0;
                expected = best;
            }
            if (total < expected + SLACK + TAIL + Chirp.LENGTH) return;
            long heard = expected;
            double direct = 0;
            for (long s = Math.max(0, expected - SLACK); s <= expected + SLACK; s++) {
                double m = match(s);
                if (m > direct) { direct = m; heard = s; }
            }
            if (direct < usual * 0.3) {
                listener.deaf();
                if (++missed > 4) { locked = false; base = expected + Chirp.LENGTH; continue; }
                expected += Chirp.PERIOD;
                base = expected - SLACK;
                continue;
            }
            missed = 0;
            usual += (direct - usual) * 0.1;
            double sum = 0;
            int n = 0;
            for (long s = Math.max(0, heard - 1300); s < heard - 100; s++, n++) sum += at(s) * at(s);
            byte[] profile = new byte[BINS];
            for (int b = 0; b < BINS; b++) {
                double most = 0;
                for (int i = 0; i < STEP; i++) most = Math.max(most, match(heard + b * STEP + i));
                profile[b] = pack(most / direct);
            }
            Ranging.Tone them = answer;
            if (them != otherFor) {
                otherFor = them;
                other = them == null ? null : new Ranging.Walk(them);
                otherBehind = them == null ? null : new Ranging.Walk(them);
            }
            boolean theirs = false; // the other phone spoke during this one, which is not an echo of anything
            if (them != null && heard - Chirp.PERIOD >= Math.max(0, total - ring.length)) {
                double after = other.after(this::at, heard, Ranging.between(this::at, heard, own));
                if (second != null) { // the other microphone may face the other phone when this one doesn't
                    double behind = otherBehind.after(this::behind, heard, Ranging.between(this::behind, heard, own));
                    if (Double.isNaN(after) && !Double.isNaN(behind)) after = behind + Ranging.FAR_MIC;
                }
                if (!Double.isNaN(after)) { listener.other(heard, after); theirs = true; }
            }
            if (!theirs) listener.ping(heard, direct, 20 * Math.log10(Math.sqrt(sum / Math.max(1, n)) + 1), high(heard), profile,
                    second == null ? null : otherEar(heard, direct));
            expected = heard + Chirp.PERIOD;
            base = expected - 1300;
        }
    }
}
