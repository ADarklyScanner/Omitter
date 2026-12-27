package site.referralmarket.liminalmap;

import java.util.ArrayList;
import java.util.List;

/**
 * Lines up one lap with the next. Steps drift, but steel, wiring and appliances bend the magnetic field
 * into a pattern that stays put, so walking the same stretch again gives the same readings.
 */
final class Laps {
    private static final double SPACING = 0.3;
    private static final int LONG = 16; // about 5 metres to compare
    private static final double TURN = Math.toRadians(2), STRETCH = 0.08, SAME = 0.35; // how wrong a step, and a match, may be
    private static final double ALIKE = 1.3, ELSEWHERE = 2.5; // fitting this nearly as well this far away means it could be either
    private static final double CLASH = 12, TELLS = 5; // dB of Wi-Fi and Bluetooth: too unlike to be one place, and enough to pick between two
    private static final double CLOSE = Math.toRadians(0.1), LOST = Math.toRadians(10); // how far off a camera step's direction may be

    /** How unlike the Wi-Fi and Bluetooth around two steps were, in dB, or NaN when too little was heard to say. */
    interface Radio { double apart(int a, int b); }
    Radio radio = (a, b) -> Double.NaN;

    static final class Match {
        final int a, b; // two steps that were in the same place
        final boolean sure;
        Match(int a, int b, boolean sure) { this.a = a; this.b = b; this.sure = sure; }
    }

    // what was walked: direction, length and how far off the direction may be, for each step
    private final List<double[]> steps = new ArrayList<>();
    private double[] fix = new double[0], stretch = new double[0]; // corrections found so far
    private double[][] place = {{0, 0, 0}}; // x, y and direction after each step
    // the magnetic pattern, evenly spaced along the way
    private final List<double[]> marks = new ArrayList<>(); // strength, upward part, step, in a pocket or not
    private double along, nextMark;
    private double[] lastReading;
    final List<Match> matches = new ArrayList<>();
    double missed; // the furthest apart two sightings of one spot were before lining them up
    boolean loosened; // the camera came back turned, so the next step it measures may be turned to suit
    private int[] hope; // a match that needs a second opinion
    private int quiet;

    int count() { return steps.size(); }

    /** Where step n ended; 0 is the start. */
    double[] place(int n) { return place[Math.min(n, place.length - 1)]; }

    /** How far the direction of step n was off. */
    double turned(int n) {
        // the path already has it added up; adding it again for every sighting made a long walk crawl
        int m = Math.min(Math.min(n, fix.length), place.length - 1);
        return m <= 0 ? 0 : place[m][2] - steps.get(m - 1)[0];
    }

    /** field is what was read during the step: strength and its upward part, or null. True when earlier steps moved. */
    boolean step(double heading, double length, double[] field, boolean pocket) {
        return step(heading, length, field, pocket, TURN, STRETCH);
    }

    /** A step the camera measured, good to a centimetre or so. */
    void sure(double heading, double length, double[] field) {
        double loose = loosened ? LOST : CLOSE;
        loosened = false;
        step(heading, length, field, false, loose, 0.01);
    }

    /**
     * The camera lost its place and came back turned. Which way it faces from here is only as good as the compass,
     * so a later lap may turn the path at this point to lay it over an earlier one.
     */
    void bend() { loosened = true; }

    /** Steps counted from shaking only guess at length. This one's came from shaking; the guess is kept, to be rescaled as more is learned. */
    void guessed(double guess) { steps.get(steps.size() - 1)[3] = guess; }

    /** Makes every guessed step this much of its guess. */
    void stride(double share) {
        for (double[] s : steps) if (s[3] > 0) s[1] = s[3] * share;
        rebuild();
    }

    /** A new walk on the same map, begun where the walk that started with this step began. Its directions start out unsure. */
    void again(int start) {
        double[] at = place[place.length - 1], to = place(start);
        int from = steps.size();
        step(Math.atan2(to[1] - at[1], to[0] - at[0]) - turned(from), Math.hypot(to[0] - at[0], to[1] - at[1]), null, false, Math.toRadians(15), STRETCH);
        matches.add(new Match(start, from + 1, true));
        lastReading = null;
        hope = null;
        loosened = false;
        solve();
    }

    /** Goes straight to a known spot, without having walked there. */
    void jump(double x, double y) {
        double[] at = place[place.length - 1];
        step(Math.atan2(y - at[1], x - at[0]) - turned(steps.size()), Math.hypot(x - at[0], y - at[1]), null, false, CLOSE, 0.01);
        lastReading = null;
        hope = null;
    }

    private boolean step(double heading, double length, double[] field, boolean pocket, double loose, double stretchy) {
        steps.add(new double[]{heading, length, loose, 0, stretchy});
        fix = java.util.Arrays.copyOf(fix, steps.size());
        stretch = java.util.Arrays.copyOf(stretch, steps.size());
        double[] at = place[place.length - 1];
        double h = heading + turned(steps.size());
        double[][] more = java.util.Arrays.copyOf(place, place.length + 1);
        more[place.length] = new double[]{at[0] + Math.cos(h) * length, at[1] + Math.sin(h) * length, h};
        place = more;
        boolean moved = false;
        if (field != null) {
            if (lastReading != null) {
                while (nextMark <= along + length) {
                    double f = (nextMark - along) / length;
                    marks.add(new double[]{lastReading[0] + (field[0] - lastReading[0]) * f,
                            lastReading[1] + (field[1] - lastReading[1]) * f, steps.size() - (f < 0.5 ? 1 : 0), pocket ? 1 : 0});
                    // a held phone reads what is an arm's length ahead, where the body gets to one mark later
                    if (!pocket && marks.size() > 1) marks.get(marks.size() - 2)[2] = marks.get(marks.size() - 1)[2];
                    nextMark += SPACING;
                    moved |= look();
                }
            } else nextMark = along + length;
            lastReading = field;
        }
        along += length;
        return moved;
    }

    /** Has the last stretch been walked before, in either direction? */
    private boolean look() {
        int n = marks.size() - 1; // the newest one may still move
        if (quiet > 0) quiet--;
        if (n < LONG * 2 + 6) return false;
        double mean = 0, mean2 = 0, spread = 0;
        for (int i = n - LONG; i < n; i++) { mean += marks.get(i)[0] / LONG; mean2 += marks.get(i)[1] / LONG; }
        for (int i = n - LONG; i < n; i++) {
            spread += sq(marks.get(i)[0] - mean) + sq(marks.get(i)[1] - mean2);
            if (marks.get(i)[3] != marks.get(n - 1)[3]) return false;
        }
        spread = Math.sqrt(spread / LONG);
        if (spread < 2) { hope = null; return false; } // nothing to recognise here
        int bestAt = -1;
        boolean bestBack = false;
        double best = Math.min(12, spread * 0.45);
        List<double[]> fits = new ArrayList<>(); // how well, the step, and how unlike the signals were, for everywhere that fits
        double bestRadio = Double.NaN;
        for (int end = LONG; end < n - LONG - 6; end++) {
            for (int back = 0; back < 2; back++) {
                double off = 0, limit = best * best * ALIKE * ALIKE * LONG;
                for (int i = 0; i < LONG && off < limit; i++) {
                    double[] now = marks.get(n - 1 - i), then = marks.get(back == 0 ? end - 1 - i : end - LONG + i);
                    off += sq(now[0] - then[0]) + sq(now[1] - then[1]);
                }
                if (off >= limit) continue;
                double fit = Math.sqrt(off / LONG);
                int then = (int) marks.get(back == 0 ? end - 1 : end - LONG)[2];
                double heard = radio.apart(then, (int) marks.get(n - 1)[2]);
                if (heard > CLASH) continue; // different signals, so a different place however the field reads
                fits.add(new double[]{fit, then, heard});
                if (fit >= best) continue;
                // it must also be somewhere near where the steps say
                int a = (int) marks.get(back == 0 ? end - 1 : end - LONG)[2], b = (int) marks.get(n - 1)[2];
                double[] p = place(a), q = place(b);
                double far = Math.hypot(p[0] - q[0], p[1] - q[1]), walked = (n - end) * SPACING;
                if (far > Math.min(6, 1 + walked * 0.12)) continue;
                double turn = Math.cos(p[2] - q[2]);
                if (back == 0 ? turn < 0.5 : turn > -0.5) continue;
                best = fit;
                bestRadio = heard;
                bestAt = back == 0 ? end - 1 : end - LONG;
                bestBack = back == 1;
            }
        }
        if (bestAt < 0) { hope = null; return false; }
        // look-alike places, such as one store aisle and the next, read the same: then it says nothing about where this is
        double[] here = place((int) marks.get(bestAt)[2]);
        for (double[] f : fits) {
            double[] there = place((int) f[1]);
            if (f[2] - bestRadio > TELLS) continue; // the signals say it is the best one and not this
            if (f[0] < best * ALIKE && Math.hypot(there[0] - here[0], there[1] - here[1]) > ELSEWHERE) { hope = null; return false; }
        }
        boolean agrees = hope != null && hope[1] == (bestBack ? 1 : 0)
                && Math.abs(bestAt - hope[0] - (bestBack ? hope[2] - n : n - hope[2])) <= 1;
        if (!agrees) { hope = new int[]{bestAt, bestBack ? 1 : 0, n}; return false; }
        if (n - hope[2] < 3 || quiet > 0) return false; // give it another metre
        quiet = 5;
        double[] one = place((int) marks.get(bestAt)[2]), two = place((int) marks.get(n - 1)[2]);
        missed = Math.max(missed, Math.hypot(one[0] - two[0], one[1] - two[1]));
        matches.add(new Match((int) marks.get(bestAt)[2], (int) marks.get(n - 1)[2], false));
        settle();
        return true;
    }

    private static double sq(double x) { return x * x; }

    /** Spreads the drift over all the steps in between, so matched places meet again. Drops matches that make no sense. */
    private void settle() {
        if (matches.size() > 60) { // thin out the oldest half, laps repeat themselves
            for (int i = matches.size() / 2; i > 0; i -= 2) if (!matches.get(i).sure) matches.remove(i);
        }
        for (int again = 0; again < 4; again++) {
            solve();
            Match worst = null;
            double most = 0.9;
            for (Match m : matches) {
                if (m.sure) continue;
                double[] p = place(m.a), q = place(m.b);
                double off = Math.hypot(p[0] - q[0], p[1] - q[1]);
                if (off > most) { most = off; worst = m; }
            }
            if (worst == null) return;
            matches.remove(worst);
        }
    }

    /** Distances to a phone that stayed put: after which step, x and y on from there, metres, and which walk. */
    private List<double[]> ranges = new ArrayList<>();
    private static final int ROWS = 48, EARLY = 40;
    private static final double NEAR = 0.2, ODD = 0.6; // how wrong a distance may be, and where it starts to count for less

    void ranges(List<double[]> all) {
        List<double[]> some = new ArrayList<>();
        int skip = Math.max(1, (all.size() + ROWS - 1) / ROWS);
        for (int i = 0; i < all.size(); i += skip) some.add(all.get(i));
        ranges = some;
        settle();
    }

    /** Where each walk's other phone seems to be, going by the path as it stands. */
    private java.util.Map<Integer, double[]> stays() {
        java.util.Map<Integer, List<double[]>> from = new java.util.HashMap<>();
        for (double[] r : ranges) {
            double[] p = place((int) r[0]);
            from.computeIfAbsent((int) r[4], key -> new ArrayList<>()).add(new double[]{p[0] + r[1], p[1] + r[2], r[3]});
        }
        java.util.Map<Integer, double[]> out = new java.util.HashMap<>();
        for (java.util.Map.Entry<Integer, List<double[]>> e : from.entrySet()) {
            // the start of a walk has drifted least, so it says best where the other phone is
            double[] at = Ranging.locate(e.getValue().subList(0, Math.min(e.getValue().size(), EARLY)));
            if (at != null) out.put(e.getKey(), at);
        }
        return out;
    }

    private void solve() {
        int n = steps.size(), k = matches.size();
        if (k == 0 && ranges.isEmpty()) { fix = new double[n]; stretch = new double[n]; rebuild(); return; }
        rebuild();
        java.util.Map<Integer, double[]> stay = stays();
        List<double[]> used = new ArrayList<>();
        for (double[] r : ranges) if (stay.containsKey((int) r[4]) && (int) r[0] <= n) used.add(r);
        int rows = 2 * k + used.size();
        if (rows == 0) { fix = new double[n]; stretch = new double[n]; rebuild(); return; }
        for (int round = 0; round < 3; round++) {
            rebuild();
            double[][] by = new double[rows][]; // how each match's gap reacts to each correction
            double[] gap = new double[rows];
            for (int m = 0; m < used.size(); m++) {
                double[] r = used.get(m), at = stay.get((int) r[4]);
                int b = (int) r[0];
                double qx = place[b][0] + r[1], qy = place[b][1] + r[2];
                double d = Math.max(0.05, Math.hypot(qx - at[0], qy - at[1])), ux = (qx - at[0]) / d, uy = (qy - at[1]) / d;
                double[] row = new double[2 * n];
                double off = d - r[3], now = 0;
                double w = Math.abs(off) < ODD ? 1 : ODD * ODD / (off * off); // bounced off a wall, most likely
                for (int i = 0; i < b; i++) {
                    double[] from = place[i], to = place[i + 1];
                    double dx = qx - from[0], dy = qy - from[1], sx = to[0] - from[0], sy = to[1] - from[1];
                    double turn = -dy * ux + dx * uy, grow = (sx * ux + sy * uy) / (1 + stretch[i]);
                    row[i] = w * turn * steps.get(i)[2];
                    row[n + i] = w * grow * steps.get(i)[4];
                    now += w * (turn * fix[i] + grow * stretch[i]);
                }
                by[2 * k + m] = row;
                gap[2 * k + m] = now - w * off;
            }
            for (int m = 0; m < k; m++) {
                int a = matches.get(m).a, b = matches.get(m).b;
                double[] p = place[a], q = place[b];
                double[] x = new double[2 * n], y = new double[2 * n];
                double rx = p[0] - q[0], ry = p[1] - q[1]; // wanted: 0
                for (int i = 0; i < b; i++) {
                    double[] from = place[i], to = place[i + 1];
                    double dx = i < a ? q[0] - p[0] : q[0] - from[0], dy = i < a ? q[1] - p[1] : q[1] - from[1];
                    x[i] = -dy * steps.get(i)[2];
                    y[i] = dx * steps.get(i)[2];
                    rx += -dy * fix[i];
                    ry += dx * fix[i];
                    if (i >= a) {
                        double sx = to[0] - from[0], sy = to[1] - from[1];
                        x[n + i] = sx * steps.get(i)[4] / (1 + stretch[i]);
                        y[n + i] = sy * steps.get(i)[4] / (1 + stretch[i]);
                        rx += sx / (1 + stretch[i]) * stretch[i];
                        ry += sy / (1 + stretch[i]) * stretch[i];
                    }
                }
                by[2 * m] = x;
                by[2 * m + 1] = y;
                gap[2 * m] = rx;
                gap[2 * m + 1] = ry;
            }
            double[][] s = new double[rows][rows];
            for (int i = 0; i < rows; i++) {
                for (int j = 0; j <= i; j++) {
                    double sum = 0;
                    for (int c = 0; c < 2 * n; c++) sum += by[i][c] * by[j][c];
                    s[i][j] = s[j][i] = sum;
                }
                s[i][i] += i < 2 * k ? SAME * SAME : NEAR * NEAR;
            }
            double[] pull = cholesky(s, gap);
            for (int c = 0; c < n; c++) {
                double f = 0, g = 0;
                for (int i = 0; i < rows; i++) { f += by[i][c] * pull[i]; g += by[i][n + c] * pull[i]; }
                fix[c] = f * steps.get(c)[2];
                stretch[c] = Math.max(-0.4, Math.min(0.4, g * steps.get(c)[4]));
            }
        }
        rebuild();
    }

    private void rebuild() {
        double[][] all = new double[steps.size() + 1][];
        all[0] = new double[]{0, 0, 0};
        double off = 0;
        for (int i = 0; i < steps.size(); i++) {
            off += fix[i];
            double h = steps.get(i)[0] + off, l = steps.get(i)[1] * (1 + stretch[i]);
            all[i + 1] = new double[]{all[i][0] + Math.cos(h) * l, all[i][1] + Math.sin(h) * l, h};
        }
        place = all;
    }

    static double[] cholesky(double[][] s, double[] b) {
        int n = b.length;
        double[][] l = new double[n][n];
        for (int i = 0; i < n; i++) {
            for (int j = 0; j <= i; j++) {
                double sum = s[i][j];
                for (int k = 0; k < j; k++) sum -= l[i][k] * l[j][k];
                l[i][j] = i == j ? Math.sqrt(Math.max(sum, 1e-12)) : sum / l[j][j];
            }
        }
        double[] x = b.clone();
        for (int i = 0; i < n; i++) { for (int k = 0; k < i; k++) x[i] -= l[i][k] * x[k]; x[i] /= l[i][i]; }
        for (int i = n - 1; i >= 0; i--) { for (int k = i + 1; k < n; k++) x[i] -= l[k][i] * x[k]; x[i] /= l[i][i]; }
        return x;
    }
}
