package site.referralmarket.liminalmap;

import java.util.ArrayList;
import java.util.List;

/** Picks real echoes out of one ping: ones that stand out, keep coming, and are not the floor, the ceiling or the person. */
final class Echoes {
    private static final int NEAREST = Sonar.bin(0.5), KEEP = 4, PAST = 42;
    private static final float CLEAR = 8, WEAK = 0.45f; // dB above what is around it, and share of the strongest
    private final float[][] memory = new float[PAST][];
    private float[] still; // what has stayed at the same distance while the phone moved
    private int remembered, sorted;
    private final double[][] before = {{}, {}, {}};

    /** Pairs of distance in metres and loudness with distance evened out. moving: the phone is turning or walking. */
    double[] pick(byte[] profile, boolean moving) {
        float[] v = Glide.standout(profile);
        if (moving) memory[remembered++ % PAST] = v.clone();
        if (remembered > 15 && remembered - sorted >= 5) learn();
        if (still != null) for (int i = 0; i < v.length; i++) v[i] -= still[i];
        double strongest = 0; // far echoes are fainter, so distance counts
        for (int i = NEAREST; i < v.length; i++) if (v[i] >= CLEAR) strongest = Math.max(strongest, Sonar.unpack(profile[i]) * i);
        List<Double> now = new ArrayList<>();
        for (int i = NEAREST; i < v.length - 1; i++) {
            if (v[i] < CLEAR || Sonar.unpack(profile[i]) * i < strongest * WEAK) continue;
            boolean top = true;
            for (int j = Math.max(NEAREST, i - 5); j <= Math.min(v.length - 1, i + 5); j++) top &= v[j] < v[i] || j == i || v[j] == v[i] && j > i;
            if (top) now.add((double) i);
        }
        double[] found = new double[KEEP * 2];
        int n = 0;
        for (double bin : now) {
            double r = Sonar.metres(bin);
            int seen = 0;
            for (double[] b : before) if (near(b, r)) seen++;
            if (seen < 2 || n >= KEEP * 2) continue;
            found[n++] = r;
            found[n++] = Sonar.unpack(profile[(int) bin]) * r;
        }
        before[2] = before[1];
        before[1] = before[0];
        before[0] = new double[now.size()];
        for (int i = 0; i < now.size(); i++) before[0][i] = Sonar.metres(now.get(i));
        return java.util.Arrays.copyOf(found, n);
    }

    private void learn() {
        sorted = remembered;
        int have = Math.min(remembered, PAST);
        still = new float[Sonar.BINS];
        float[] past = new float[have];
        for (int i = 0; i < still.length; i++) {
            for (int j = 0; j < have; j++) past[j] = memory[j][i];
            java.util.Arrays.sort(past);
            still[i] = 1.3f * Math.max(0, past[have * 2 / 5]);
        }
    }

    private static boolean near(double[] list, double r) {
        for (double x : list) if (Math.abs(x - r) < 0.12) return true;
        return false;
    }
}
