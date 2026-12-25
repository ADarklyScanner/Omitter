package site.referralmarket.liminalmap;

import java.util.Arrays;

/**
 * How fast the phone is moving, going by the echoes. Walking toward a wall makes its echo come sooner each time, so
 * the right speed is the one that makes a second and a half of echoes line up best. Slow, careful walking hardly
 * shakes the phone, and steps alone would miss it.
 */
final class Glide {
    private static final int HALF = 6, EVERY = 2, LONG = HALF * 2 + 1;
    private static final double FAST = 0.15; // steps of speed tried, in metres a second
    private static final int FROM = Sonar.bin(0.45);
    private static final double ARM = 0.4, APART = 0.05;
    private static final int TURNS = 21, FAR = 84, SPEEDS = 9;

    private final float[][] seen = new float[LONG][]; // how far each echo stands out from what is around it
    private final double[][] aims = new double[LONG][];
    private final long[] when = new long[LONG];
    private final float[][] memory = new float[40][];
    private int count, remembered;
    private final double[] score = new double[SPEEDS];
    private double[] before = new double[SPEEDS], older = new double[SPEEDS];
    long at; // the moment the last answer was about

    /** The echoes standing out in dB, without the floor, the ceiling and the person, which stay put while the rest moves. */
    static float[] standout(byte[] profile) {
        int n = profile.length;
        float[] raw = new float[n], out = new float[n], around = new float[41];
        for (int i = 0; i < n; i++) raw[i] = (profile[i] & 255) / 2.5f;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < 41; j++) around[j] = raw[Math.max(0, Math.min(n - 1, i + j - 20))];
            Arrays.sort(around);
            out[i] = Math.max(-4, Math.min(14, raw[i] - around[20]));
        }
        return out;
    }

    /** Metres a second a moment ago, or -1 when it is not time for an answer. */
    double add(long ms, float[] aim, byte[] profile) {
        float[] now = standout(profile);
        memory[remembered++ % memory.length] = now;
        float[] moving = now.clone();
        int have = Math.min(remembered, memory.length);
        if (have > 15) {
            float[] past = new float[have];
            for (int i = FROM; i < now.length; i++) {
                for (int j = 0; j < have; j++) past[j] = memory[j][i];
                Arrays.sort(past);
                moving[i] = Math.max(-4, now[i] - 1.3f * Math.max(0, past[have * 2 / 5]));
            }
        }
        int slot = count % LONG;
        seen[slot] = moving;
        aims[slot] = new double[]{aim[0], aim[1]};
        when[slot] = ms;
        count++;
        if (count < LONG || count % EVERY != 0) return -1;
        int first = count - LONG;
        if (ms - when[first % LONG] > LONG * 200) return -1; // there was a break in the listening
        return speed(first);
    }

    private double speed(int first) {
        int middle = first + HALF;
        at = when[middle % LONG];
        double gx = 0, gy = 0;
        for (int k = 0; k < LONG; k++) { gx += aims[k][0]; gy += aims[k][1]; }
        double g = Math.max(1e-6, Math.hypot(gx, gy)), facing = Math.atan2(aims[middle % LONG][1], aims[middle % LONG][0]);
        gx /= g; gy /= g;
        double[] line = new double[LONG], weight = new double[LONG];
        for (int s = 0; s < SPEEDS; s++) {
            double[] tops = new double[TURNS];
            for (int a = 0; a < TURNS; a++) {
                double th = facing + Math.toRadians((a - TURNS / 2) * 8), nx = Math.cos(th), ny = Math.sin(th), all = 3;
                for (int k = 0; k < LONG; k++) {
                    int q = (first + k) % LONG;
                    double moved = s * FAST * (when[q] - at) / 1000.0;
                    line[k] = nx * (gx * moved + ARM * aims[q][0]) + ny * (gy * moved + ARM * aims[q][1]);
                    weight[k] = Math.max(0, aims[q][0] * nx + aims[q][1] * ny);
                    all += weight[k];
                }
                for (int d = 0; d < FAR; d++) {
                    double sum = 0;
                    for (int k = 0; k < LONG; k++) {
                        int bin = Sonar.bin(0.45 + d * APART - line[k]);
                        if (bin >= FROM && bin < Sonar.BINS) sum += weight[k] * seen[(first + k) % LONG][bin];
                    }
                    tops[a] = Math.max(tops[a], sum / all);
                }
            }
            Arrays.sort(tops);
            score[s] = (tops[TURNS - 1] + tops[TURNS - 2] + tops[TURNS - 3] + tops[TURNS - 4]) / 4;
        }
        int best = 0;
        for (int s = 1; s < SPEEDS; s++) if (total(s) > total(best)) best = s;
        double gain = total(best) - total(0);
        older = before;
        before = score.clone();
        return gain > 1.2 ? best * FAST : 0;
    }

    private double total(int s) { return score[s] * 2 + before[s] + older[s] * 0.5; }
}
