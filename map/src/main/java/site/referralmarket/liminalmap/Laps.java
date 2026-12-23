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
    private int[] hope; // a match that needs a second opinion
    private int quiet;

    int count() { return steps.size(); }

    /** Where step n ended; 0 is the start. */
    double[] place(int n) { return place[Math.min(n, place.length - 1)]; }

    /** How far the direction of step n was off. */
    double turned(int n) {
        double sum = 0;
        for (int i = 0; i < Math.min(n, fix.length); i++) sum += fix[i];
        return sum;
    }

    /** field is what was read during the step: strength and its upward part, or null. True when earlier steps moved. */
    boolean step(double heading, double length, double[] field, boolean pocket) {
        return step(heading, length, field, pocket, TURN, STRETCH);
    }

    /** A step the camera measured, good to a centimetre or so. */
    void sure(double heading, double length, double[] field) { step(heading, length, field, false, Math.toRadians(0.1), 0.01); }

    /** Steps counted from shaking only guess at length. This one's came from shaking. */
    void guessed() { steps.get(steps.size() - 1)[3] = steps.get(steps.size() - 1)[1]; }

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
        solve();
    }

    /** Goes straight to a known spot, without having walked there. */
    void jump(double x, double y) {
        double[] at = place[place.length - 1];
        sure(Math.atan2(y - at[1], x - at[0]) - turned(steps.size()), Math.hypot(x - at[0], y - at[1]), null);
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
        for (int end = LONG; end < n - LONG - 6; end++) {
            for (int back = 0; back < 2; back++) {
                double off = 0, limit = best * best * LONG;
                for (int i = 0; i < LONG && off < limit; i++) {
                    double[] now = marks.get(n - 1 - i), then = marks.get(back == 0 ? end - 1 - i : end - LONG + i);
                    off += sq(now[0] - then[0]) + sq(now[1] - then[1]);
                }
                if (off >= limit) continue;
                // it must also be somewhere near where the steps say
                int a = (int) marks.get(back == 0 ? end - 1 : end - LONG)[2], b = (int) marks.get(n - 1)[2];
                double[] p = place(a), q = place(b);
                double far = Math.hypot(p[0] - q[0], p[1] - q[1]), walked = (n - end) * SPACING;
                if (far > Math.min(6, 1 + walked * 0.12)) continue;
                double turn = Math.cos(p[2] - q[2]);
                if (back == 0 ? turn < 0.5 : turn > -0.5) continue;
                best = Math.sqrt(off / LONG);
                bestAt = back == 0 ? end - 1 : end - LONG;
                bestBack = back == 1;
            }
        }
        if (bestAt < 0) { hope = null; return false; }
        boolean agrees = hope != null && hope[1] == (bestBack ? 1 : 0)
                && Math.abs(bestAt - hope[0] - (bestBack ? hope[2] - n : n - hope[2])) <= 1;
        if (!agrees) { hope = new int[]{bestAt, bestBack ? 1 : 0, n}; return false; }
        if (n - hope[2] < 3 || quiet > 0) return false; // give it another metre
        quiet = 5;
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

    private void solve() {
        int n = steps.size(), k = matches.size();
        if (k == 0) { fix = new double[n]; stretch = new double[n]; rebuild(); return; }
        for (int round = 0; round < 3; round++) {
            rebuild();
            double[][] by = new double[2 * k][]; // how each match's gap reacts to each correction
            double[] gap = new double[2 * k];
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
            double[][] s = new double[2 * k][2 * k];
            for (int i = 0; i < 2 * k; i++) {
                for (int j = 0; j <= i; j++) {
                    double sum = 0;
                    for (int c = 0; c < 2 * n; c++) sum += by[i][c] * by[j][c];
                    s[i][j] = s[j][i] = sum;
                }
                s[i][i] += SAME * SAME;
            }
            double[] pull = cholesky(s, gap);
            for (int c = 0; c < n; c++) {
                double f = 0, g = 0;
                for (int i = 0; i < 2 * k; i++) { f += by[i][c] * pull[i]; g += by[i][n + c] * pull[i]; }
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
