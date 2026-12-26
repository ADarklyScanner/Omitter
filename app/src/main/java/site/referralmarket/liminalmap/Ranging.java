package site.referralmarket.liminalmap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * How far apart two phones are, from sound. Each one chirps and hears both chirps with its own microphone, so it
 * only has to say how long after its own the other's came. The two phones' clocks never need to agree.
 *
 * The walking phone chirps up, as it always does. The one that stays put answers with a longer chirp that slides
 * down, about once a second, a little later in the walker's rhythm each time, so the two are not stuck on top of
 * each other.
 */
final class Ranging {
    private static final double SOUND = 343, IN_PHONE = 0.05; // m/s; from a phone's speaker to its own microphone
    static final int PERIOD = Chirp.PERIOD, ANSWER = 1152, BEAT = 8 * PERIOD + 1440;
    private static final int STEP = 3;
    private static final int REACH = 48; // samples either side, for dropping low pitches
    private static final int SKIP = 480, BEFORE = 1400; // the walker's own chirp and nearest echoes; how far a bounce can trail
    private static final double LIKE = 0.3; // 1 is the chirp alone; a noise or the wrong chirp reaches about a quarter

    /** What the second microphone adds: it sits about 10 cm farther from the speaker than the first. In samples. */
    static final int FAR_MIC = 14;

    private Ranging() { }

    /** A distance for reading: to the nearest half foot close by, whole feet farther off. */
    static String feet(double metres) {
        double feet = metres * 3.281;
        double near = Math.round(feet * 2) / 2.0;
        if (near >= 10) return Math.round(feet) + " ft";
        return (near == Math.rint(near) ? String.valueOf((int) near) : String.valueOf(near)) + " ft";
    }

    /** What a phone listens for: a slide in pitch, faded at both ends. */
    static final class Tone {
        final double[] cos, sin;
        private final double[] highPass = new double[2 * REACH + 1];
        Tone(int length, double fromHz, double toHz) {
            cos = new double[length];
            sin = new double[length];
            double seconds = length / (double) Chirp.RATE;
            for (int i = 0; i < length; i++) {
                double t = i / (double) Chirp.RATE;
                double angle = 2 * Math.PI * (fromHz * t + (toHz - fromHz) * t * t / (2 * seconds));
                double fade = Math.sin(Math.PI * (i + 0.5) / length);
                cos[i] = Math.cos(angle) * fade;
                sin[i] = Math.sin(angle) * fade;
            }
            double cut = 0.8 * Math.min(fromHz, toHz) / Chirp.RATE; // below the tone there is only the room
            double pass = 0;
            for (int i = -REACH; i <= REACH; i++) {
                double window = 0.54 + 0.46 * Math.cos(Math.PI * i / REACH);
                highPass[i + REACH] = -(i == 0 ? 2 * cut : Math.sin(2 * Math.PI * cut * i) / (Math.PI * i)) * window;
                pass -= highPass[i + REACH];
            }
            for (int i = 0; i < highPass.length; i++) highPass[i] /= pass;
            highPass[REACH] += 1;
        }
        int length() { return cos.length; }

        /** How much is going on from here, for this tone's length, leaving out every pitch well below it. */
        double energy(Samples s, long from) {
            double sum = 0;
            for (int i = 0; i < length(); i++) {
                double v = 0;
                for (int j = -REACH; j <= REACH; j++) v += highPass[j + REACH] * s.at(Math.max(0, from + i + j));
                sum += v * v;
            }
            return sum;
        }
    }

    static Tone walkers(Chirp c) { return new Tone(Chirp.LENGTH, c.lowHz, c.highHz); }

    /** The other phone's chirp to go with the walker's: the same pitches downward. Too wide a one gets the quiet band. */
    static Tone answer(Chirp c) {
        boolean wide = c.highHz - c.lowHz > 10000;
        return new Tone(ANSWER, wide ? 22000 : c.highHz, wide ? 17500 : c.lowHz);
    }

    interface Samples { double at(long sample); }

    private static double match(Samples s, long from, Tone t) {
        double a = 0, b = 0;
        for (int i = 0; i < t.length(); i++) {
            double v = s.at(from + i);
            a += v * t.cos[i];
            b += v * t.sin[i];
        }
        return Math.sqrt(a * a + b * b);
    }

    /** Where between samples a peak really is, from the ones either side of it. */
    static double between(Samples s, long at, Tone t) {
        double a = match(s, at - 1, t), b = match(s, at, t), c = match(s, at + 1, t), bend = a - 2 * b + c;
        return bend >= 0 ? at : at + Math.max(-0.5, Math.min(0.5, 0.5 * (a - c) / bend));
    }

    /**
     * Where a tone first arrives among the starts from..to, or NaN when nothing stands out. The first arrival is the
     * straight line; louder ones after it are off the walls. around: the stretch repeats, so a bounce can be at its end.
     * before: how loud the same stretch was last time, or null. What was there then is our own chirp coming back,
     * not the other phone, which only speaks once in a while. loud is filled in for next time.
     */
    static double first(Samples s, long from, long to, Tone t, boolean around, float[] before, float[] loud) {
        int n = loud.length;
        for (int i = 0; i < n; i++) loud[i] = (float) match(s, from + i * STEP, t);
        float[] fresh = loud;
        if (before != null) {
            fresh = new float[n];
            for (int i = 0; i < n; i++) {
                float was = 0;
                for (int j = Math.max(0, i - 3); j <= Math.min(n - 1, i + 3); j++) was = Math.max(was, before[j]);
                fresh[i] = Math.max(0, loud[i] - 1.4f * was);
            }
        }
        int best = 0;
        for (int i = 1; i < n; i++) if (fresh[i] > fresh[best]) best = i;
        float[] sorted = loud.clone();
        if (before != null) for (int i = 0; i < n; i++) sorted[i] = Math.abs(loud[i] - before[i]); // how much it wavers by itself
        Arrays.sort(sorted);
        if (fresh[best] < 6 * sorted[n / 2] || fresh[best] < 4 * t.length() || fresh[best] < 0.45f * loud[best]) return Double.NaN;
        // something new can still be a click or a voice; only the right chirp has this shape
        double top = 0, energy = 1;
        long loudest = from + best * STEP;
        for (long x = Math.max(from, from + best * STEP - 2); x <= from + best * STEP + 2; x++) {
            double m = match(s, x, t);
            if (m <= top) continue;
            top = m;
            loudest = x;
        }
        energy += t.energy(s, loudest); // talk, steps and a TV are lower than the chirps and must not drown them out
        if (top * top < LIKE * LIKE * energy * t.length() / 4) return Double.NaN;
        int pick = best;
        for (int back = 1; back <= BEFORE / STEP; back++) {
            int i = best - back;
            if (i < 0) { if (!around) break; i += n; }
            // the straight line can be far quieter than a bounce, as when a phone faces away
            if (fresh[i] >= 0.1f * fresh[best] && fresh[i] >= 6 * sorted[n / 2] && fresh[i] >= fresh[(i + n - 1) % n] && fresh[i] >= fresh[(i + 1) % n]) pick = i;
        }
        long at = from + pick * STEP, peak = at;
        double most = 0;
        for (long x = Math.max(from, at - 4); x <= at + 4; x++) {
            double m = match(s, x, t);
            if (m > most) { most = m; peak = x; }
        }
        return between(s, peak, t);
    }

    /** The walker's side: looks between its own chirps for the other phone's. */
    static final class Walk {
        private final Tone answer;
        private final float[][] past = new float[3][]; // the last few stretches
        private int have;
        private long last = Long.MIN_VALUE;

        Walk(Tone answer) { this.answer = answer; }

        /** How long after the chirp before own the other one arrived, in samples, or NaN. exact: own, between samples. */
        double after(Samples s, long own, double exact) {
            long start = own - PERIOD; // the stretch before this chirp, which is all in by now
            float[] loud = new float[(PERIOD - SKIP - answer.length()) / STEP];
            if (Math.abs(own - last - PERIOD) >= 100) have = 0; // a gap, so nothing to compare with
            float[] before = null;
            if (have >= past.length) {
                before = past[0].clone(); // the loudest each spot has been lately
                for (float[] p : past) for (int i = 0; i < before.length; i++) before[i] = Math.max(before[i], p[i]);
            }
            double at = first(s, start + SKIP, start + PERIOD - answer.length(), answer, false, before, loud);
            past[have++ % past.length] = loud;
            last = own;
            return before == null ? Double.NaN : at - (exact - PERIOD);
        }
    }

    /** Metres apart, from how long after its own chirp the walker heard the other, and before its own the other heard the walker. */
    static double metres(double walker, double other) {
        double w = ((walker - other) % PERIOD + PERIOD) % PERIOD;
        if (w > 0.9 * PERIOD) w -= PERIOD;
        return w / Chirp.RATE * SOUND / 2 + IN_PHONE;
    }

    /**
     * Puts the two halves together on the walking phone. One wrong reading off a wall is common, so a distance only
     * counts when another of the last two is near it.
     */
    static final class Meter {
        private static final long TOGETHER = 500; // milliseconds: both halves are of the same beat
        private double mine, theirs;
        private long mineAt = -100000, theirsAt = -100000;
        private final double[] last = {Double.NaN, Double.NaN};
        private int next, have;
        private final double[] kept = new double[3];
        private long keptAt = -100000;

        double mine(double after, long at) { mine = after; mineAt = at; return both(); }
        double theirs(double before, long at) { theirs = before; theirsAt = at; return both(); }

        private double both() {
            if (Math.abs(mineAt - theirsAt) > TOGETHER) return Double.NaN;
            double d = metres(mine, theirs);
            long at = Math.max(mineAt, theirsAt);
            mineAt = theirsAt = -100000; // each half is used once
            if (d < -0.3 || d > 15) return Double.NaN;
            boolean agrees = Math.abs(d - last[0]) < 1 || Math.abs(d - last[1]) < 1;
            last[next++ % 2] = d;
            return agrees ? Math.max(0, steady(d, at)) : Double.NaN;
        }

        /** The middle of the last three, so one reading off a wall doesn't show. A bounce only ever reads long. */
        private double steady(double d, long at) {
            if (at - keptAt > 5000) have = 0;
            keptAt = at;
            kept[have++ % 3] = d;
            if (have == 1) return d;
            if (have == 2) return Math.min(kept[0], kept[1]);
            double[] three = kept.clone();
            Arrays.sort(three);
            return three[1];
        }
    }

    /** The ears of the phone that stays put: finds its own answer every beat, and the walker's chirp just before it. */
    static final class Stay {
        interface Listener {
            /** before: samples from the walker's chirp to our own, within one period. */
            void heard(double before);
            /** Loudness of our own chirp, or 0 when we could not hear it. */
            void own(double loudness);
        }

        private final double[] ring = new double[BEAT * 2];
        private final Tone walker, answer;
        private final Listener listener;
        private long total, base, expected = -1;
        private int missed;

        Stay(Chirp chirp, Listener listener) {
            walker = walkers(chirp);
            answer = answer(chirp);
            this.listener = listener;
        }

        private double at(long sample) { return ring[(int) (sample % ring.length)]; }

        void feed(short[] samples, int offset, int stride, int frames) {
            for (int i = 0; i < frames; i++) {
                ring[(int) (total % ring.length)] = samples[offset + i * stride];
                total++;
                if (total % 960 == 0) work();
            }
        }

        private void work() {
            if (expected < 0) {
                if (total < base + BEAT + answer.length() + 8) return;
                double at = first(this::at, base, base + BEAT, answer, false, null, new float[BEAT / STEP]);
                if (Double.isNaN(at)) { base += BEAT; listener.own(0); return; }
                expected = Math.round(at);
                missed = 0;
            }
            if (total < expected + 64 + answer.length()) return;
            long own = expected;
            double most = 0;
            for (long s = Math.max(0, expected - 32); s <= expected + 32; s++) {
                double m = match(this::at, s, answer);
                if (m > most) { most = m; own = s; }
            }
            if (most < 20 * answer.length()) {
                listener.own(0);
                if (++missed > 3) { expected = -1; base = total; } else expected += BEAT;
                return;
            }
            missed = 0;
            listener.own(most);
            double exact = between(this::at, own, answer);
            long end = own - walker.length() - 16, start = end - PERIOD;
            if (start >= Math.max(0, total - ring.length)) {
                double at = first(this::at, start, end, walker, true, null, new float[PERIOD / STEP]);
                if (!Double.isNaN(at)) listener.heard(((exact - at) % PERIOD + PERIOD) % PERIOD);
            }
            expected = own + BEAT;
        }
    }

    /**
     * Where the phone that stays put is, from distances measured at known places: {x, y, metres} each. Null until
     * they were taken from far enough apart to say. Returns {x, y, typical error}.
     */
    static double[] locate(List<double[]> from) { return locate(from, 1); }

    /** The same for distances that are {@code rough} times less exact than chirps. */
    static double[] locate(List<double[]> from, double rough) {
        int n = from.size();
        if (n < 8) return null;
        double cx = 0, cy = 0;
        double[] far = new double[n];
        for (int i = 0; i < n; i++) { cx += from.get(i)[0] / n; cy += from.get(i)[1] / n; far[i] = from.get(i)[2]; }
        Arrays.sort(far);
        List<double[]> ends = new ArrayList<>();
        for (int k = 0; k < 8; k++) {
            double x = cx + Math.cos(k * Math.PI / 4) * far[n / 2], y = cy + Math.sin(k * Math.PI / 4) * far[n / 2];
            for (int round = 0; round < 30; round++) {
                double a = 1e-6, b = 0, c = 1e-6, gx = 0, gy = 0;
                for (double[] f : from) {
                    double d = Math.max(0.05, Math.hypot(x - f[0], y - f[1])), ux = (x - f[0]) / d, uy = (y - f[1]) / d, off = d - f[2];
                    double w = Math.abs(off) < 0.3 * rough ? 1 : 0.3 * rough / Math.abs(off); // one bounced off a wall can't drag it far
                    a += w * ux * ux; b += w * ux * uy; c += w * uy * uy; gx += w * ux * off; gy += w * uy * off;
                }
                double det = a * c - b * b;
                if (det < 1e-9) break;
                x -= (c * gx - b * gy) / det;
                y -= (a * gy - b * gx) / det;
            }
            double cost = 0;
            for (double[] f : from) cost += huber((Math.hypot(x - f[0], y - f[1]) - f[2]) / rough);
            ends.add(new double[]{x, y, cost});
        }
        ends.sort((p, q) -> Double.compare(p[2], q[2]));
        double[] best = ends.get(0);
        for (double[] other : ends) { // a walk in a straight line fits just as well on either side of it
            if (Math.hypot(other[0] - best[0], other[1] - best[1]) > rough && other[2] < best[2] * 2 + 0.2) return null;
        }
        double a = 0, b = 0, c = 0, squares = 0;
        int good = 0;
        for (double[] f : from) {
            double d = Math.max(0.05, Math.hypot(best[0] - f[0], best[1] - f[1])), ux = (best[0] - f[0]) / d, uy = (best[1] - f[1]) / d, off = d - f[2];
            if (Math.abs(off) > 0.8 * rough) continue;
            a += ux * ux; b += ux * uy; c += uy * uy; squares += off * off; good++;
        }
        double weakest = (a + c - Math.sqrt((a - c) * (a - c) + 4 * b * b)) / 2; // pinned down in every direction?
        if (good < 8 || good < n / 2 || weakest < Math.max(1, good * 0.08)) return null;
        return new double[]{best[0], best[1], Math.sqrt(squares / good)};
    }

    private static double huber(double off) {
        double a = Math.abs(off);
        return a < 0.3 ? a * a : 0.6 * a - 0.09;
    }
}
