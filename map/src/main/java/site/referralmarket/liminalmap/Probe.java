package site.referralmarket.liminalmap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Looks hard in one direction. A second or two of chirps from the same spot are added up, what the speaker and the
 * phone's own body do to the sound is taken out, and the two microphones are compared: an echo from straight ahead
 * reaches the near end of the phone first, one from behind reaches the far end first.
 */
final class Probe {
    static final int BLOCK = 5; // chirps added up at a time
    static final int REACH = 1480; // samples after the chirp, about 5 metres
    private static final int N = 4096, LEAD = 1000, KEEP = 4;
    private static final double SOUND = 343, NEAREST = 0.16;

    static final class Echo {
        final double metres, clear; // how far, and how many dB above the noise
        final double facing;        // 1 straight ahead, 0 to the side, -1 behind, or NaN when only one microphone heard it
        final boolean again;        // twice as far as something louder, so it may be the same thing bouncing twice
        Echo(double metres, double clear, double facing, boolean again) { this.metres = metres; this.clear = clear; this.facing = facing; this.again = again; }
        boolean ahead() { return Double.isNaN(facing) || facing > 0.55; }
    }

    private final double[] chirpRe = new double[N], chirpIm = new double[N];
    private final Chirp chirp;
    private final List<double[][]> looks = new ArrayList<>(); // the last few blocks: loudness after the chirp for each microphone
    private final List<double[]> found = new ArrayList<>(); // and how far each stood above its noise
    double[] loud = {}; // dB above the noise, one for each sample, for drawing
    double steady; // 0 to 1, how alike the latest chirps were

    Probe(Chirp chirp) {
        this.chirp = chirp;
        for (int i = 0; i < Chirp.LENGTH; i++) chirpRe[i] = chirp.cos[i];
        fft(chirpRe, chirpIm, false);
    }

    static double metres(double sample) { return sample * SOUND / 2 / Chirp.RATE; }

    void forget() { looks.clear(); found.clear(); loud = new double[0]; }

    /** near is the microphone next to the speaker, far the other one or null. Both hold BLOCK + 1 chirps or more. False when no chirp was heard. */
    boolean add(double[] near, double[] far) {
        int first = first(near);
        if (first < 0) { steady = 0; return false; }
        double[] a = new double[LEAD + REACH + Chirp.LENGTH], b = far == null ? null : new double[a.length], before = null;
        double alike = 0;
        int n = 0, at = first;
        for (int k = 0; at + REACH + Chirp.LENGTH < near.length && k < BLOCK; k++) {
            at = peak(near, at - 12, at + 12);
            double[] one = new double[a.length];
            for (int i = 0; i < a.length; i++) {
                int j = at - LEAD + i;
                if (j < 0 || j >= near.length) continue;
                one[i] = near[j];
                a[i] += near[j];
                if (b != null) b[i] += far[j];
            }
            if (before != null) alike += same(before, one);
            before = one;
            n++;
            at += Chirp.PERIOD;
        }
        if (n < 2) return false;
        steady = Math.max(0, alike / (n - 1));
        double[][] own = bare(a), other = null; // the chirp taken out
        double[] direct = new double[N * 2]; // what comes straight across the phone, which every echo is shaped like
        for (int i = -14; i < 40; i++) {
            double fade = i < 0 ? 1 + i / 14.0 : i < 24 ? 1 : 1 - (i - 24) / 16.0;
            direct[LEAD + i] = own[0][LEAD + i] * fade;
            direct[N + LEAD + i] = own[1][LEAD + i] * fade;
        }
        double[][] sharp = shaped(own, direct);
        if (b != null) other = shaped(bare(b), direct);
        looks.add(new double[][]{sharp[0], sharp[1], other == null ? null : other[0], other == null ? null : other[1]});
        if (looks.size() > KEEP) { looks.remove(0); found.remove(0); }
        found.add(level(looks.subList(looks.size() - 1, looks.size()), 0));
        loud = level(looks, 0);
        return true;
    }

    private int first(double[] v) {
        double most = 0, sum = 0;
        int best = -1, to = Math.min(v.length - Chirp.LENGTH, Chirp.PERIOD + 200);
        for (int i = 0; i < to; i++) {
            double m = match(v, i);
            sum += m;
            if (m > most) { most = m; best = i; }
        }
        if (most < 10 * sum / to || most < 500) return -1;
        return best < LEAD ? best + Chirp.PERIOD : best;
    }

    private int peak(double[] v, int from, int to) {
        double most = -1;
        int best = from;
        for (int i = Math.max(0, from); i <= to; i++) { double m = match(v, i); if (m > most) { most = m; best = i; } }
        return best;
    }

    private double match(double[] v, int at) {
        if (at < 0 || at + Chirp.LENGTH > v.length) return 0;
        double p = 0, q = 0;
        for (int i = 0; i < Chirp.LENGTH; i++) { p += v[at + i] * chirp.cos[i]; q += v[at + i] * chirp.sin[i]; }
        return Math.sqrt(p * p + q * q);
    }

    /** How alike two chirps' echoes are, leaving out the chirp itself. */
    private static double same(double[] a, double[] b) {
        double ab = 0, aa = 0, bb = 0;
        for (int i = LEAD + 260; i < LEAD + 900; i++) { ab += a[i] * b[i]; aa += a[i] * a[i]; bb += b[i] * b[i]; }
        return ab / Math.sqrt(aa * bb + 1e-9);
    }

    /** Takes the known chirp out, leaving a spike for every time it was heard. */
    private double[][] bare(double[] v) {
        double[] re = Arrays.copyOf(v, N), im = new double[N];
        fft(re, im, false);
        divide(re, im, chirpRe, chirpIm, chirp.name.equals("wide") ? 0.02 : 0.3, true); // few pitches leave little to divide by
        fft(re, im, true);
        return new double[][]{re, im};
    }

    private static double[][] shaped(double[][] v, double[] direct) {
        double[] re = v[0].clone(), im = v[1].clone(), dr = Arrays.copyOf(direct, N), di = Arrays.copyOfRange(direct, N, 2 * N);
        // the spike should stay where the chirp was heard, so the shape is moved to the start
        double[] sr = new double[N], si = new double[N];
        for (int i = 0; i < N; i++) { sr[i] = dr[(i + LEAD) % N]; si[i] = di[(i + LEAD) % N]; }
        fft(re, im, false);
        fft(sr, si, false);
        divide(re, im, sr, si, 0.03, false);
        int from = N, to = 0; // the pitches that came through, eased in and out so that a spike has no ripples beside it
        double most = 0;
        for (int i = 0; i <= N / 2; i++) most = Math.max(most, sq(sr[i]) + sq(si[i]));
        for (int i = 0; i <= N / 2; i++) if (sq(sr[i]) + sq(si[i]) > most * 0.03) { from = Math.min(from, i); to = Math.max(to, i); }
        for (int i = 0; i < N; i++) {
            double f = i < from || i > to ? 0 : 0.54 - 0.46 * Math.cos(2 * Math.PI * (i - from) / Math.max(1, to - from));
            re[i] *= f;
            im[i] *= f;
        }
        fft(re, im, true);
        return new double[][]{re, im};
    }

    /** Divides wave by wave, but not where there is next to nothing to divide by. one keeps only the half that turns one way, whose size is loudness. */
    private static void divide(double[] re, double[] im, double[] byRe, double[] byIm, double least, boolean one) {
        double most = 0;
        for (int i = 0; i < N; i++) most = Math.max(most, byRe[i] * byRe[i] + byIm[i] * byIm[i]);
        for (int i = 0; i < N; i++) {
            double p = byRe[i] * byRe[i] + byIm[i] * byIm[i], under = p + least * most;
            double r = (re[i] * byRe[i] + im[i] * byIm[i]) / under, m = (im[i] * byRe[i] - re[i] * byIm[i]) / under;
            if (one && i > N / 2) r = m = 0;
            re[i] = r;
            im[i] = m;
        }
    }

    /** dB above the noise for each sample after the chirp, averaged over some blocks. */
    private static double[] level(List<double[][]> some, int mic) {
        double[] power = new double[REACH], quiet = new double[700];
        for (double[][] l : some) {
            for (int i = 0; i < REACH; i++) power[i] += sq(l[mic * 2][LEAD + i]) + sq(l[mic * 2 + 1][LEAD + i]);
            for (int i = 0; i < quiet.length; i++) quiet[i] += sq(l[mic * 2][150 + i]) + sq(l[mic * 2 + 1][150 + i]);
        }
        Arrays.sort(quiet);
        double noise = quiet[quiet.length / 2] * 1.4 + 1e-12;
        double[] out = new double[REACH];
        for (int i = 0; i < REACH; i++) out[i] = 10 * Math.log10(power[i] / noise + 1e-6);
        return out;
    }

    private static double sq(double x) { return x * x; }

    /** Position between samples, and height, of everything that stands clear of the noise and of what is around it. */
    private static List<double[]> peaks(double[] v, double least) {
        List<double[]> list = new ArrayList<>();
        int from = (int) (NEAREST * 2 / SOUND * Chirp.RATE);
        for (int i = Math.max(from, 1); i < v.length - 1; i++) {
            if (v[i] < least || v[i] < v[i - 1] || v[i] <= v[i + 1]) continue;
            double around = 0;
            int n = 0;
            for (int j = Math.max(from, i - 60); j < Math.min(v.length, i + 60); j++) { around += v[j]; n++; }
            if (v[i] < around / n + 5) continue;
            double dip1 = v[i], dip2 = v[i]; // a ripple on the side of a bigger one is not another thing
            for (int j = i - 1; j >= from && v[j] <= v[i]; j--) dip1 = Math.min(dip1, v[j]);
            for (int j = i + 1; j < v.length && v[j] <= v[i]; j++) dip2 = Math.min(dip2, v[j]);
            if (v[i] - Math.max(dip1, dip2) < 4) continue;
            double bend = v[i - 1] - 2 * v[i] + v[i + 1];
            list.add(new double[]{i + (bend == 0 ? 0 : 0.5 * (v[i - 1] - v[i + 1]) / bend), v[i]});
        }
        return list;
    }

    /** What is there, nearest first. Only what came back in most of the latest looks. */
    List<Echo> echoes() {
        List<Echo> out = new ArrayList<>();
        if (looks.isEmpty()) return out;
        List<double[]> all = peaks(loud, 10);
        double direct = 0;
        for (int i = 0; i < 10; i++) direct = Math.max(direct, loud[i]);
        boolean two = looks.get(0)[2] != null;
        double most = 0;
        for (double[] p : all) most = Math.max(most, p[1] + 20 * Math.log10(p[0]));
        List<double[]> kept = new ArrayList<>();
        for (double[] p : all) {
            if (p[1] + 20 * Math.log10(p[0]) < most - 26) continue; // next to the loudest thing it could be anything
            if (p[1] + 20 * Math.log10(metres(p[0])) < direct - 61) continue; // fainter than anything worth the name: the phone itself still ringing
            int seen = 0;
            int at = (int) Math.round(p[0]);
            for (double[] look : found) {
                double here = -99;
                for (int i = at - 3; i <= at + 3; i++) here = Math.max(here, look[Math.min(REACH - 1, i)]);
                if (here > 6) seen++;
            }
            for (double[] q : all) if (q != p && Math.abs(q[0] - p[0]) < 11 && q[1] > p[1] + 9) seen = 0; // the foot of something much louder
            if (seen * 3 >= found.size() * 2) kept.add(p);
        }
        double apart = two ? apart() : 0;
        for (double[] p : kept) {
            boolean again = false;
            for (double[] q : kept) again |= q[0] > 60 && Math.abs(p[0] - 2 * q[0]) < 14 && q[1] > p[1] + 6;
            out.add(new Echo(metres(p[0]), p[1], two ? facing(p[0], apart) : Double.NaN, again));
        }
        return out;
    }

    /** Samples it takes sound to get from one microphone to the other, going by the chirp itself. */
    private double apart() {
        double[] v = level(looks, 1);
        int best = 22;
        double most = 12;
        for (int i = 8; i < 32; i++) if (v[i] > most) { most = v[i]; best = i; }
        return best;
    }

    /** Slides what the far microphone heard along what the near one did, around one echo. */
    private double facing(double at, double apart) {
        int middle = LEAD + (int) Math.round(at), most = (int) Math.ceil(apart) + 3, best = 0;
        double[] score = new double[2 * most + 1];
        double top = 0, own = 0, sum = 0;
        for (double[][] l : looks) {
            for (int i = -5; i <= 5; i++) own += sq(l[0][middle + i]) + sq(l[1][middle + i]);
            for (int d = -most; d <= most; d++) {
                double r = 0, m = 0;
                for (int i = -5; i <= 5; i++) {
                    int j = middle + i, k = Math.min(N - 1, j + d);
                    r += l[0][j] * l[2][k] + l[1][j] * l[3][k];
                    m += l[1][j] * l[2][k] - l[0][j] * l[3][k];

                }
                score[d + most] += Math.sqrt(r * r + m * m);
            }
        }
        for (int d = -most; d <= most; d++) { sum += score[d + most]; if (score[d + most] > top) { top = score[d + most]; best = d; } }
        if (own == 0 || top < 1.8 * sum / score.length) return Double.NaN;
        return Math.max(-1, Math.min(1, best / apart));
    }

    static void fft(double[] re, double[] im, boolean back) {
        int n = re.length;
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i < j) { double t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
        }
        for (int len = 2; len <= n; len *= 2) {
            double a = 2 * Math.PI / len * (back ? 1 : -1);
            for (int k = 0; k < len / 2; k++) {
                double c = Math.cos(a * k), s = Math.sin(a * k);
                for (int i = k; i < n; i += len) {
                    int q = i + len / 2;
                    double r = re[q] * c - im[q] * s, m = re[q] * s + im[q] * c;
                    re[q] = re[i] - r; im[q] = im[i] - m; re[i] += r; im[i] += m;
                }
            }
        }
        if (back) for (int i = 0; i < n; i++) { re[i] /= n; im[i] /= n; }
    }
}
