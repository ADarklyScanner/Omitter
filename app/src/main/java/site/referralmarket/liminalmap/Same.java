package site.referralmarket.liminalmap;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Works out whether two maps show the same place, and how one lies on the other. Every way of laying the
 * walls of one over the other is tried, and every way of laying its mirror image, which can't be right.
 * In the same place one way fits clearly better than all others; between different places it doesn't.
 */
final class Same {
    static final double FITS = 0.44, CLEARLY = 0.13; // set from pieces of a real walk against each other, against rooms of other proportions and against made-up homes
    private static final double NEAR = 1.8; // metres from the path that count as looked at

    /** Where the second map's start belongs on the first and how far it is turned. fit is 1 when perfect, next is the best fit anywhere else. */
    double x, y, turn, fit = -1, next = -1;
    boolean little; // too little was mapped to tell
    boolean strangers; // each heard plenty of Wi-Fi networks, and none in common

    boolean sure() { return !strangers && fit >= FITS && fit - next >= CLEARLY; }

    private final int n;
    private final double cell;
    private final double[] cos, sin;

    private Same(int n, double cell) {
        this.n = n;
        this.cell = cell;
        cos = new double[n / 2];
        sin = new double[n / 2];
        for (int i = 0; i < n / 2; i++) { cos[i] = Math.cos(2 * Math.PI * i / n); sin[i] = Math.sin(2 * Math.PI * i / n); }
    }

    /** A way already known. */
    static Same laid(double x, double y, double turn) {
        Same s = new Same(2, 1);
        s.x = x; s.y = y; s.turn = turn;
        return s;
    }

    static Same find(Mapper.Picture a, Mapper.Picture b) {
        double[] ma = middle(a.path), mb = middle(b.path);
        double ra = reach(a.path, ma) + NEAR + 0.5, rb = reach(b.path, mb) + NEAR + 0.5, size = ra + rb + Math.max(ra, rb); // room to slide one along the other
        int n = size <= 128 * 0.17 ? 128 : 256;
        Same s = new Same(n, Math.max(0.1, size / n));
        s.strangers = strangers(a, b);
        s.little = count(a) < 150 || count(b) < 150 || a.metres < 30 || b.metres < 30; // a short walk could be nearly any room
        if (s.little || s.strangers) return s;
        s.search(a, b, ma, mb);
        return s;
    }

    private static int count(Mapper.Picture p) { return p.walls.length / 4 + p.shape.length / 4; }

    private static boolean strangers(Mapper.Picture a, Mapper.Picture b) {
        Set<String> one = networks(a), two = networks(b);
        if (one.size() < 5 || two.size() < 5) return false;
        one.retainAll(two);
        return one.isEmpty();
    }

    private static Set<String> networks(Mapper.Picture p) {
        Set<String> all = new HashSet<>(); // a shared map only has numbers, which say nothing
        for (Mapper.Device d : p.devices) if (d.kind.equals(Signals.WIFI) && d.address.contains(":")) all.add(d.address.toLowerCase(Locale.US));
        return all;
    }

    private static double[] middle(float[] path) {
        double[] m = new double[2];
        for (int i = 0; i < path.length; i += 3) { m[0] += path[i] * 3.0 / path.length; m[1] += path[i + 1] * 3.0 / path.length; }
        return m;
    }

    private static double reach(float[] path, double[] m) {
        double r = 0;
        for (int i = 0; i < path.length; i += 3) r = Math.max(r, Math.hypot(path[i] - m[0], path[i + 1] - m[1]));
        return r;
    }

    // one map as waves: walls where someone looked, where that was, and walls squared
    private double[][] fa, fb;
    private double looked;
    private int side = 1; // -1 for the mirror image

    private void search(Mapper.Picture a, Mapper.Picture b, double[] ma, double[] mb) {
        double[][] first = image(a, ma, 0);
        looked = sum(first[1]);
        fa = waves(first[0], first[1], first[2]);
        double[] top = {-1, 0, 0, 0};
        int turns = 72;
        double[] each = new double[turns];
        for (int i = 0; i < turns; i++) {
            double[] f = best(b, mb, 2 * Math.PI * i / turns, null);
            each[i] = f[0];
            if (f[0] > top[0]) top = f;
        }
        for (int i = 0; i < turns; i++) {
            double t = 2 * Math.PI * i / turns;
            boolean other = Math.abs(Math.IEEEremainder(t - top[3], 2 * Math.PI)) > Math.toRadians(25);
            next = Math.max(next, other ? each[i] : best(b, mb, t, top)[0]);
        }
        side = -1;
        for (int i = 0; i < turns; i++) next = Math.max(next, best(b, mb, 2 * Math.PI * i / turns, null)[0]);
        side = 1;
        double rough = top[3];
        for (int d = -4; d <= 4; d++) {
            if (d == 0) continue;
            double[] f = best(b, mb, rough + Math.toRadians(d), null);
            if (f[0] > top[0] && Math.hypot(f[1] - top[1], f[2] - top[2]) < 0.5) top = f;
        }
        fit = top[0];
        turn = top[3];
        double c = Math.cos(turn), s = Math.sin(turn);
        x = ma[0] + top[1] - mb[0] * c + mb[1] * s;
        y = ma[1] + top[2] - mb[0] * s - mb[1] * c;
        fa = fb = null;
    }

    /** The best way to lay b over a at one angle: how well it fits and how far to move it. Leaves out anything near a spot already found. */
    private double[] best(Mapper.Picture b, double[] mb, double t, double[] but) {
        double[][] second = image(b, mb, t);
        double least = 0.5 * Math.min(looked, sum(second[1]));
        fb = waves(second[0], second[1], second[2]);
        double[] one = over(1, 1, 0, 0), two = over(0, 1, 1, 0), three = over(2, 1, 1, 2);
        double[] top = {-1, 0, 0, t};
        for (int k = 0; k < n * n; k++) {
            double m = one[2 * k];
            if (m < least || m < 1) continue;
            double ab = one[2 * k + 1], sa = two[2 * k], sb = two[2 * k + 1], saa = three[2 * k], sbb = three[2 * k + 1];
            double r = (ab - sa * sb / m) / Math.sqrt(Math.max((saa - sa * sa / m) * (sbb - sb * sb / m), 1e-9));
            if (r <= top[0]) continue;
            double dx = ((k / n + n / 2) % n - n / 2) * cell, dy = ((k % n + n / 2) % n - n / 2) * cell;
            if (but != null && Math.hypot(dx - but[1], dy - but[2]) < 0.8) continue;
            top = new double[]{r, dx, dy, t};
        }
        return top;
    }

    private static double sum(double[] v) { double s = 0; for (double x : v) s += x; return s; }

    private double[][] image(Mapper.Picture p, double[] m, double t) {
        double c = Math.cos(t), s = Math.sin(t);
        double wide = 0.13 / cell;
        double[] near = new double[n * n], wall = new double[n * n];
        int r = (int) (NEAR / cell);
        for (int i = 0; i < p.path.length; i += 3) {
            int k = at(p.path[i] - m[0], side * (p.path[i + 1] - m[1]), c, s);
            if (k < 0 || near[k] == 2) continue;
            for (int dx = -r; dx <= r; dx++) for (int dy = -r; dy <= r; dy++) {
                int x = k / n + dx, y = k % n + dy;
                if (dx * dx + dy * dy <= r * r && x >= 0 && y >= 0 && x < n && y < n && near[x * n + y] == 0) near[x * n + y] = 1;
            }
            near[k] = 2; // done from here
        }
        for (int i = 0; i < near.length; i++) if (near[i] > 1) near[i] = 1;
        for (int i = 0; i < p.walls.length; i += 4) {
            int k = at(p.walls[i] - m[0], side * (p.walls[i + 1] - m[1]), c, s);
            if (k >= 0) wall[k] += 1;
        }
        for (int i = 0; i < p.shape.length; i += 4) {
            if (p.shape[i + 2] < 0.3 || p.shape[i + 2] > 2) continue;
            int k = at(p.shape[i] - m[0], side * (p.shape[i + 1] - m[1]), c, s);
            if (k >= 0) wall[k] += 0.5;
        }
        for (int i = 0; i < wall.length; i++) wall[i] = Math.sqrt(Math.min(wall[i], 3));
        wall = soften(soften(wall, 1, wide), n, wide);
        double[] square = new double[n * n];
        for (int i = 0; i < wall.length; i++) { wall[i] *= near[i]; square[i] = wall[i] * wall[i]; }
        return new double[][]{wall, near, square};
    }

    private int at(double x, double y, double c, double s) {
        int i = (int) Math.round((x * c - y * s) / cell) + n / 2, j = (int) Math.round((x * s + y * c) / cell) + n / 2;
        return i < 0 || j < 0 || i >= n || j >= n ? -1 : i * n + j;
    }

    private double[] soften(double[] v, int step, double wide) {
        double[] out = new double[v.length], w = new double[6];
        double all = 0;
        for (int d = -5; d <= 5; d++) all += w[Math.abs(d)] = Math.exp(-d * d / (2 * wide * wide));
        for (int i = 0; i < v.length; i++) {
            if (v[i] == 0) continue;
            for (int d = -5; d <= 5; d++) {
                int k = i + d * step;
                if (k >= 0 && k < v.length) out[k] += v[i] * w[Math.abs(d)] / all;
            }
        }
        return out;
    }

    /** Two pictures go through at once, one as the real part and one as the imaginary, and are told apart after. */
    private double[][] waves(double[] p, double[] q, double[] r) {
        double[][] out = {new double[2 * n * n], new double[2 * n * n], new double[2 * n * n]};
        double[] two = new double[2 * n * n];
        for (int k = 0; k < n * n; k++) { two[2 * k] = p[k]; two[2 * k + 1] = q[k]; out[2][2 * k] = r[k]; }
        fft(two, false);
        fft(out[2], false);
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) {
            int k = 2 * (i * n + j), m = 2 * ((n - i) % n * n + (n - j) % n);
            out[0][k] = (two[k] + two[m]) / 2; out[0][k + 1] = (two[k + 1] - two[m + 1]) / 2;
            out[1][k] = (two[k + 1] + two[m + 1]) / 2; out[1][k + 1] = (two[m] - two[k]) / 2;
        }
        return out;
    }

    /** Sums one picture times another, for every way of moving the second. Two such sums side by side. */
    private double[] over(int i, int j, int i2, int j2) {
        double[] a = fa[i], b = fb[j], d = fa[i2], e = fb[j2], c = new double[a.length];
        for (int k = 0; k < c.length; k += 2) {
            double r = a[k] * b[k] + a[k + 1] * b[k + 1], m = a[k + 1] * b[k] - a[k] * b[k + 1];
            double r2 = d[k] * e[k] + d[k + 1] * e[k + 1], m2 = d[k + 1] * e[k] - d[k] * e[k + 1];
            c[k] = r - m2;
            c[k + 1] = m + r2;
        }
        fft(c, true);
        for (int k = 0; k < c.length; k++) c[k] /= n * n;
        return c;
    }

    private void fft(double[] v, boolean back) {
        double[] line = new double[2 * n];
        for (int i = 0; i < n; i++) {
            System.arraycopy(v, 2 * i * n, line, 0, 2 * n);
            fftLine(line, back);
            System.arraycopy(line, 0, v, 2 * i * n, 2 * n);
        }
        for (int j = 0; j < n; j++) {
            for (int i = 0; i < n; i++) { line[2 * i] = v[2 * (i * n + j)]; line[2 * i + 1] = v[2 * (i * n + j) + 1]; }
            fftLine(line, back);
            for (int i = 0; i < n; i++) { v[2 * (i * n + j)] = line[2 * i]; v[2 * (i * n + j) + 1] = line[2 * i + 1]; }
        }
    }

    private void fftLine(double[] v, boolean back) {
        for (int i = 1, j = 0; i < n; i++) {
            int bit = n >> 1;
            for (; (j & bit) != 0; bit >>= 1) j ^= bit;
            j ^= bit;
            if (i >= j) continue;
            double r = v[2 * i], m = v[2 * i + 1];
            v[2 * i] = v[2 * j]; v[2 * i + 1] = v[2 * j + 1]; v[2 * j] = r; v[2 * j + 1] = m;
        }
        for (int len = 2; len <= n; len *= 2) {
            for (int i = 0; i < n; i += len) for (int k = 0; k < len / 2; k++) {
                double c = cos[k * (n / len)], s = back ? sin[k * (n / len)] : -sin[k * (n / len)];
                int p = 2 * (i + k), q = p + len;
                double r = v[q] * c - v[q + 1] * s, m = v[q] * s + v[q + 1] * c;
                v[q] = v[p] - r; v[q + 1] = v[p + 1] - m; v[p] += r; v[p + 1] += m;
            }
        }
    }

    /** Rewrites a line of the second map so that it still makes sense after the first. */
    String line(String line) {
        boolean again = line.equals("W") || line.startsWith("W\t"), join = line.startsWith("J\t"), name = line.startsWith("N\t");
        if (!again && !join && !name) return line;
        String[] p = line.split("\t", -1);
        double px = 0, py = 0;
        try {
            if (p.length > 2) { px = Double.parseDouble(p[1]); py = Double.parseDouble(p[2]); }
            double c = Math.cos(turn), s = Math.sin(turn), nx = x + px * c - py * s, ny = y + px * s + py * c;
            if (name) return Mapper.name(nx, ny, Double.parseDouble(p[3]), p[4]);
            return again ? String.format(Locale.US, "W\t%.3f\t%.3f", nx, ny) : Mapper.join(nx, ny, turn + Double.parseDouble(p[3]));
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            return line;
        }
    }
}
