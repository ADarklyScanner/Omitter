package site.referralmarket.liminalmap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Straightens wall dots into lines, and tells the dots that belong to something from the ones floating on their own. */
final class Room {
    private static final double WIDE = 0.13, BIN = 0.1, GAP = 0.45, SHORT = 0.55;

    float[] lines = {}; // x1, y1, x2, y2, z of the floor under it, how solid
    double along;       // which way most walls run, 0 to a quarter turn
    float[] size = {0, 0}; // metres across, along the walls and the other way, longest first
    boolean longAcross; // the longest way is a quarter turn from along

    static Room of(float[] walls, float[] taps, float[] ground, float[] path) {
        Room r = new Room();
        List<double[]> dots = dots(walls, taps);
        r.along = direction(dots);
        List<float[]> lines = new ArrayList<>();
        Map<Integer, List<double[]>> levels = new HashMap<>();
        for (double[] d : dots) levels.computeIfAbsent((int) d[3], k -> new ArrayList<>()).add(d);
        for (Map.Entry<Integer, List<double[]>> level : levels.entrySet()) {
            float floor = floor(path, level.getKey());
            for (int i = 0; i < 40; i++) {
                float[] line = longest(level.getValue(), r.along);
                if (line == null) break;
                line[4] = floor;
                lines.add(line);
            }
        }
        r.lines = new float[lines.size() * 6];
        for (int i = 0; i < lines.size(); i++) System.arraycopy(lines.get(i), 0, r.lines, i * 6, 6);
        r.measure(ground, path);
        return r;
    }

    /** One dot for each spot on the floor plan: x, y, weight, storey. */
    private static List<double[]> dots(float[] walls, float[] taps) {
        Map<Long, double[]> spots = new HashMap<>();
        for (int i = 0; i + 3 < walls.length; i += 4) {
            int level = (int) Math.round((walls[i + 2] - 1.2) / 2.6);
            long key = (Math.round(walls[i] / 0.06) + 8192) << 32 | (Math.round(walls[i + 1] / 0.06) + 8192) << 8 | level + 64;
            double[] s = spots.computeIfAbsent(key, k -> new double[]{0, 0, 0, level, 0});
            s[0] += walls[i]; s[1] += walls[i + 1]; s[4]++;
            s[2] = Math.max(s[2], walls[i + 3]);
        }
        List<double[]> list = new ArrayList<>();
        for (double[] s : spots.values()) list.add(new double[]{s[0] / s[4], s[1] / s[4], s[2], s[3]});
        for (int i = 0; i + 2 < taps.length; i += 3) list.add(new double[]{taps[i], taps[i + 1], 3, Math.round((taps[i + 2] - 1.2) / 2.6)}); // someone touched it
        return list;
    }

    private static float floor(float[] path, int level) {
        float sum = 0;
        int n = 0;
        for (int i = 2; i < path.length; i += 3) if (Math.round(path[i] / 2.6) == level) { sum += path[i]; n++; }
        return n == 0 ? level * 2.6f : sum / n;
    }

    /** Walls mostly run two ways, square to each other. Seen along one of them, the dots pile up. */
    private static double direction(List<double[]> dots) {
        double best = 0, most = -1;
        for (int t = 0; t < 90; t++) {
            double c = Math.cos(Math.toRadians(t)), s = Math.sin(Math.toRadians(t)), sum = 0;
            Map<Integer, Double> piles = new HashMap<>();
            for (double[] d : dots) {
                double u = (d[0] * c + d[1] * s) / BIN, v = (d[1] * c - d[0] * s) / BIN;
                for (int k = 0; k < 2; k++) { // shared between neighbours, so where the edges fall doesn't matter
                    piles.merge((int) Math.floor(u) + k, d[2] * (k == 0 ? 1 - u + Math.floor(u) : u - Math.floor(u)), Double::sum);
                    piles.merge((int) Math.floor(v) + k + 100000, d[2] * (k == 0 ? 1 - v + Math.floor(v) : v - Math.floor(v)), Double::sum);
                }
            }
            for (double p : piles.values()) sum += p * p;
            if (sum > most) { most = sum; best = Math.toRadians(t); }
        }
        return best;
    }

    /** The best supported straight stretch, whose dots are then used up. Square to the other walls counts for more. */
    private static float[] longest(List<double[]> dots, double along) {
        double most = SHORT * 0.6;
        double[] best = null;
        for (int t = 0; t < 60; t++) {
            double a = along + t * Math.PI / 60, c = Math.cos(a), s = Math.sin(a), like = t % 30 == 0 ? 1.25 : 0.8;
            Map<Integer, List<double[]>> strips = new HashMap<>();
            for (double[] d : dots) {
                double off = d[1] * c - d[0] * s;
                int k = (int) Math.floor(off / WIDE);
                double[] at = {d[0] * c + d[1] * s, off, d[2]};
                strips.computeIfAbsent(k, x -> new ArrayList<>()).add(at);
                strips.computeIfAbsent(k + 1, x -> new ArrayList<>()).add(at); // strips overlap by half
            }
            for (List<double[]> strip : strips.values()) {
                if (strip.size() * BIN * 1.25 * 2 < most) continue;
                strip.sort((p, q) -> Double.compare(p[0], q[0]));
                for (int from = 0; from < strip.size(); ) {
                    int to = from, filled = 0;
                    double weight = 0, off = 0, last = -1e9;
                    while (to < strip.size() && (to == from || strip.get(to)[0] - strip.get(to - 1)[0] < GAP)) {
                        double[] d = strip.get(to++);
                        if (d[0] - last >= BIN * 0.8) { filled++; last = d[0]; }
                        weight += d[2];
                        off += d[1] * d[2];
                    }
                    double u1 = strip.get(from)[0], u2 = strip.get(to - 1)[0], length = u2 - u1, full = Math.min(1, filled * BIN / (length + BIN));
                    double worth = length * full * full * like; // dots that only cross a line don't fill it
                    if (worth > most && length >= (t % 30 == 0 ? SHORT : 0.9) && full > 0.55) {
                        most = worth;
                        best = new double[]{a, off / weight, u1, u2, Math.min(1, weight / (to - from)) * full};
                    }
                    from = to;
                }
            }
        }
        if (best == null) return null;
        double c = Math.cos(best[0]), s = Math.sin(best[0]);
        double off = best[1], u1 = best[2] - 0.1, u2 = best[3] + 0.1;
        dots.removeIf(d -> Math.abs(d[1] * c - d[0] * s - off) < WIDE * 1.2 && d[0] * c + d[1] * s > u1 && d[0] * c + d[1] * s < u2);
        return new float[]{(float) (best[2] * c - best[1] * s), (float) (best[2] * s + best[1] * c),
                (float) (best[3] * c - best[1] * s), (float) (best[3] * s + best[1] * c), 0, (float) best[4]};
    }

    /** How far the place goes along its walls and the other way: where was walked, the floor seen and the walls drawn. */
    private void measure(float[] ground, float[] path) {
        double[] span = {Double.MAX_VALUE, -Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE};
        widen(span, ground); // the camera may have seen the floor for only a part of the walk
        widen(span, path);
        double c = Math.cos(along), s = Math.sin(along);
        for (int i = 0; i + 5 < lines.length; i += 6) {
            if (lines[i + 5] < 0.25f) continue; // too faint to be drawn
            for (int end = 0; end < 4; end += 2) {
                double a = lines[i + end] * c + lines[i + end + 1] * s, b = lines[i + end + 1] * c - lines[i + end] * s;
                span[0] = Math.min(span[0], a); span[1] = Math.max(span[1], a);
                span[2] = Math.min(span[2], b); span[3] = Math.max(span[3], b);
            }
        }
        if (span[1] < span[0]) return;
        double x = span[1] - span[0], y = span[3] - span[2];
        longAcross = y > x;
        size = new float[]{(float) Math.max(x, y), (float) Math.min(x, y)};
    }

    /** Takes in these spots, apart from the odd one far out. */
    private void widen(double[] span, float[] v) {
        int n = v.length / 3;
        if (n < 3) return;
        double[] a = new double[n], b = new double[n];
        double c = Math.cos(along), s = Math.sin(along);
        for (int i = 0; i < n; i++) { a[i] = v[i * 3] * c + v[i * 3 + 1] * s; b[i] = v[i * 3 + 1] * c - v[i * 3] * s; }
        Arrays.sort(a);
        Arrays.sort(b);
        int cut = n / 100;
        span[0] = Math.min(span[0], a[cut]); span[1] = Math.max(span[1], a[n - 1 - cut]);
        span[2] = Math.min(span[2], b[cut]); span[3] = Math.max(span[3], b[n - 1 - cut]);
    }

    /** The same dots, with the ones that have hardly any company made fainter. */
    static float[] company(float[] v) {
        Grid near = new Grid(0.3);
        for (int i = 0; i + 3 < v.length; i += 4) near.add(near.key(v[i], v[i + 1], v[i + 2]), 1);
        float[] out = v.clone();
        for (int i = 0; i + 3 < v.length; i += 4) {
            float all = 0;
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
                all += near.get(near.key(v[i] + dx * 0.3, v[i + 1] + dy * 0.3, v[i + 2] + dz * 0.3));
            }
            out[i + 3] = v[i + 3] * Math.max(0.05f, Math.min(1, (all - 6) / 20));
        }
        return out;
    }
}
