package site.referralmarket.liminalmap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** How busy each part of the floor is with Wi-Fi, Bluetooth and cell signals. */
final class Signals {
    static final String ALL = "Everything", WIFI = "Wi-Fi", BLUETOOTH = "Bluetooth", CELL = "Cell";
    private static final double SIZE = 0.5, REACH = 1.2;
    // a signal says nothing this far from everywhere it was heard, and leaving those spots out keeps a huge map quick
    private static final double FAR = 7, CLOSE = 4;
    private static final double[] FADE = new double[1601]; // worked out once: how much a place this far off counts

    static {
        for (int i = 0; i < FADE.length; i++) FADE[i] = Math.exp(-(i / 100.0) / (2 * REACH * REACH));
    }

    private Signals() { }

    /** floor is x, y, z, value, how solid for each spot walked. Gives the same shape back for each kind, in half metre spots. */
    static Map<String, float[]> floor(List<Mapper.Device> devices, float[] floor, double along) {
        double co = Math.cos(along), si = Math.sin(along);
        Map<Long, float[]> spots = new HashMap<>();
        for (int i = 0; i + 4 < floor.length; i += 5) {
            long a = Math.round((floor[i] * co + floor[i + 1] * si) / SIZE), b = Math.round((floor[i + 1] * co - floor[i] * si) / SIZE), c = Math.round(floor[i + 2] / 2);
            float[] s = spots.computeIfAbsent((a + 4096) << 32 | (b + 4096) << 8 | c + 64,
                    k -> new float[]{(float) ((a * co - b * si) * SIZE), (float) ((a * si + b * co) * SIZE), 0, 0, 0});
            s[2] += floor[i + 2]; s[3]++; s[4] = Math.max(s[4], floor[i + 4]);
        }
        float[][] at = spots.values().toArray(new float[0][]);
        for (float[] s : at) s[2] /= s[3];
        Map<Long, List<Integer>> near = new HashMap<>(); // which spots are in each square
        for (int i = 0; i < at.length; i++) near.computeIfAbsent(square(at[i][0], at[i][1], 0, 0), k -> new ArrayList<>()).add(i);
        Map<String, double[]> power = new HashMap<>();
        double[] sum = new double[at.length], all = new double[at.length], closest = new double[at.length], there = new double[at.length];
        int[] reached = new int[at.length];
        Arrays.fill(closest, FAR * FAR);
        for (Mapper.Device d : devices) {
            List<double[]> heard = gather(d.heard);
            if (heard.size() < 3) continue; // passing by, not part of the place
            int count = 0;
            for (double[] h : heard) {
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dy = -2; dy <= 2; dy++) {
                        List<Integer> in = near.get(square(h[0], h[1], dx, dy));
                        if (in == null) continue;
                        for (int i : in) {
                            double x = h[0] - at[i][0], y = h[1] - at[i][1], z = h[2] - at[i][2], d2 = x * x + y * y + z * z;
                            if (d2 >= FAR * FAR) continue;
                            if (closest[i] >= FAR * FAR) reached[count++] = i;
                            if (d2 < closest[i]) { closest[i] = d2; there[i] = h[3]; }
                            if (d2 >= CLOSE * CLOSE) continue;
                            double w = FADE[(int) (d2 * 100)];
                            sum[i] += w * h[3];
                            all[i] += w;
                        }
                    }
                }
            }
            double[] total = power.computeIfAbsent(d.kind, k -> new double[at.length]);
            for (int n = 0; n < count; n++) { // its strength here, going by the closest places it was heard
                int i = reached[n];
                total[i] += Math.pow(10, (all[i] > 0.01 ? sum[i] / all[i] : there[i]) / 10);
                sum[i] = all[i] = 0;
                closest[i] = FAR * FAR;
            }
        }
        Map<String, float[]> out = new HashMap<>();
        double[] mixed = new double[at.length];
        int[] kinds = new int[at.length];
        for (Map.Entry<String, double[]> e : power.entrySet()) {
            double[] p = e.getValue();
            // spots this kind never reaches are left blank, not given a made up floor for the colours to start from
            int n = 0;
            for (double x : p) if (x > 0) n++;
            float[] v = new float[n * 5];
            double[] sorted = new double[n];
            for (int i = 0, k = 0; i < p.length; i++) {
                if (p[i] <= 0) continue;
                p[i] = 10 * Math.log10(p[i]);
                sorted[k] = p[i];
                put(v, k++, at[i], (float) p[i]);
            }
            out.put(e.getKey(), v);
            // the three kinds are measured differently, so together only their order counts
            Arrays.sort(sorted);
            for (int i = 0; i < p.length; i++) {
                if (p[i] == 0) continue; // a strength in dBm is never exactly nothing
                mixed[i] += rank(sorted, p[i]);
                kinds[i]++;
            }
        }
        int n = 0;
        for (int k : kinds) if (k > 0) n++;
        if (n > 0) {
            float[] v = new float[n * 5];
            for (int i = 0, k = 0; i < mixed.length; i++) if (kinds[i] > 0) put(v, k++, at[i], (float) (mixed[i] / kinds[i]));
            out.put(ALL, v);
        }
        return out;
    }

    private static void put(float[] v, int i, float[] at, float value) {
        v[i * 5] = at[0]; v[i * 5 + 1] = at[1]; v[i * 5 + 2] = at[2]; v[i * 5 + 3] = value; v[i * 5 + 4] = at[4];
    }

    private static double rank(double[] sorted, double v) {
        if (sorted.length < 2) return 0.5;
        int i = Arrays.binarySearch(sorted, v);
        return Math.max(0, i) / (double) (sorted.length - 1);
    }

    private static final double HEARD = 1; // sightings this close together count as one

    /** One average for each spot it was heard in. */
    private static List<double[]> gather(float[] heard) {
        Map<Long, double[]> spots = new HashMap<>();
        for (int i = 0; i + 3 < heard.length; i += 4) {
            long key = (Math.round(heard[i] / HEARD) * 1000003L + Math.round(heard[i + 1] / HEARD)) * 101 + Math.round(heard[i + 2] / 2);
            double[] s = spots.computeIfAbsent(key, k -> new double[5]);
            for (int j = 0; j < 4; j++) s[j] += heard[i + j];
            s[4]++;
        }
        List<double[]> list = new ArrayList<>();
        for (double[] s : spots.values()) list.add(new double[]{s[0] / s[4], s[1] / s[4], s[2] / s[4], s[3] / s[4]});
        return list;
    }

    private static long square(double x, double y, int dx, int dy) {
        return (Math.round(x / 4) + dx) * 1000003L + Math.round(y / 4) + dy;
    }

    /** Evened out with what is within half a metre, so one odd reading can't be the highest spot in the house. */
    static float[] smooth(float[] v) {
        float[] out = v.clone();
        for (int i = 0; i < v.length; i += 5) {
            float sum = 0, all = 0;
            for (int j = 0; j < v.length; j += 5) {
                float d = sq(v[i] - v[j]) + sq(v[i + 1] - v[j + 1]) + sq(v[i + 2] - v[j + 2]);
                if (d > 0.3f) continue;
                float w = v[j + 4] * (1 - d * 2.5f);
                sum += w * v[j + 3];
                all += w;
            }
            if (all > 0) out[i + 3] = sum / all;
        }
        return out;
    }

    private static float sq(float x) { return x * x; }

    /** The spots with the least and the most, as positions in the array, or null when they hardly differ. Spots passed only once don't count when there are better ones. */
    static int[] ends(float[] v, double worth) {
        int low = -1, high = -1;
        float most = 0;
        for (int i = 0; i + 4 < v.length; i += 5) most = Math.max(most, v[i + 4]);
        for (int i = 0; i + 4 < v.length; i += 5) {
            if (v[i + 4] < Math.min(most, 1.5f / Mapper.SURE)) continue;
            if (low < 0 || v[i + 3] < v[low + 3]) low = i;
            if (high < 0 || v[i + 3] > v[high + 3]) high = i;
        }
        return low < 0 || v[high + 3] - v[low + 3] < worth ? null : new int[]{low, high};
    }
}
