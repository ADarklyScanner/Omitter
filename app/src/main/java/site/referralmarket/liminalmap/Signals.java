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
        Map<String, double[]> power = new HashMap<>();
        for (Mapper.Device d : devices) {
            List<double[]> heard = gather(d.heard);
            if (heard.size() < 3) continue; // passing by, not part of the place
            double[] sum = power.computeIfAbsent(d.kind, k -> new double[at.length]);
            for (int i = 0; i < at.length; i++) sum[i] += Math.pow(10, near(heard, at[i]) / 10);
        }
        Map<String, float[]> out = new HashMap<>();
        double[] mixed = new double[at.length];
        for (Map.Entry<String, double[]> e : power.entrySet()) {
            double[] p = e.getValue();
            float[] v = new float[at.length * 5];
            for (int i = 0; i < p.length; i++) {
                p[i] = 10 * Math.log10(p[i] + 1e-15);
                put(v, i, at[i], (float) p[i]);
            }
            out.put(e.getKey(), v);
            // the three kinds are measured differently, so together only their order counts
            double[] sorted = p.clone();
            Arrays.sort(sorted);
            for (int i = 0; i < p.length; i++) mixed[i] += rank(sorted, p[i]) / power.size();
        }
        if (!power.isEmpty()) {
            float[] v = new float[at.length * 5];
            for (int i = 0; i < mixed.length; i++) put(v, i, at[i], (float) mixed[i]);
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

    /** One average for each spot it was heard in. */
    private static List<double[]> gather(float[] heard) {
        Map<Long, double[]> spots = new HashMap<>();
        for (int i = 0; i + 3 < heard.length; i += 4) {
            long key = Math.round(heard[i] / SIZE) << 32 ^ Math.round(heard[i + 1] / SIZE) & 0xffffffffL ^ (long) Math.round(heard[i + 2] / 2) << 24;
            double[] s = spots.computeIfAbsent(key, k -> new double[5]);
            for (int j = 0; j < 4; j++) s[j] += heard[i + j];
            s[4]++;
        }
        List<double[]> list = new ArrayList<>();
        for (double[] s : spots.values()) list.add(new double[]{s[0] / s[4], s[1] / s[4], s[2] / s[4], s[3] / s[4]});
        return list;
    }

    /** Its strength here, going by the closest places it was heard. */
    private static double near(List<double[]> heard, float[] at) {
        double sum = 0, all = 0, closest = 1e9, there = -120;
        for (double[] h : heard) {
            double d2 = (h[0] - at[0]) * (h[0] - at[0]) + (h[1] - at[1]) * (h[1] - at[1]) + (h[2] - at[2]) * (h[2] - at[2]);
            if (d2 < closest) { closest = d2; there = h[3]; }
            double w = Math.exp(-d2 / (2 * REACH * REACH));
            sum += w * h[3];
            all += w;
        }
        return all > 0.01 ? sum / all : there;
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
