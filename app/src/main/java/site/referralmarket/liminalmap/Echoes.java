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

    private static final int STACK = 12, DEEP = Sonar.bin(1.5), DEEPEST = 3;
    private static final float FAINT = 5; // dB, which only averaging makes worth trusting
    private final double[] pile = new double[Sonar.BINS];
    private int piled;
    private double[] sunk = {}; // what the last pile held

    /**
     * Pings from a phone held dead still, added together: the hiss evens out and a faint far wall comes up through it.
     * Pairs like pick's, only once enough have piled up, and only for what two piles in a row agree on.
     */
    double[] held(byte[] profile) {
        for (int i = 0; i < pile.length; i++) pile[i] += Sonar.unpack(profile[i]);
        if (++piled < STACK) return new double[0];
        byte[] mean = new byte[pile.length];
        for (int i = 0; i < pile.length; i++) mean[i] = Sonar.pack(pile[i] / piled);
        java.util.Arrays.fill(pile, 0);
        piled = 0;
        float[] v = Glide.standout(mean);
        if (still != null) for (int i = 0; i < v.length; i++) v[i] -= still[i];
        List<Integer> peaks = new ArrayList<>();
        for (int i = DEEP; i < v.length - 1; i++) {
            if (v[i] < FAINT) continue;
            boolean top = true;
            for (int j = i - 5; j <= Math.min(v.length - 1, i + 5); j++) top &= v[j] < v[i] || j == i || v[j] == v[i] && j > i;
            if (top) peaks.add(i);
        }
        peaks.sort((a, b) -> Float.compare(v[b], v[a]));
        double[] found = new double[DEEPEST * 2];
        double[] now = new double[peaks.size()];
        int n = 0;
        for (int k = 0; k < peaks.size(); k++) {
            double r = Sonar.metres(peaks.get(k));
            now[k] = r;
            if (n < DEEPEST * 2 && near(sunk, r)) {
                found[n++] = r;
                found[n++] = Sonar.unpack(mean[peaks.get(k)]) * r;
            }
        }
        sunk = now;
        return java.util.Arrays.copyOf(found, n);
    }

    /** It moved: what was piling up was heard from somewhere else. */
    void moved() {
        if (piled > 0) java.util.Arrays.fill(pile, 0);
        piled = 0;
        sunk = new double[0];
    }

    private int asked, agreed;

    /**
     * How much to trust each of pick's echoes, going by the other microphone: one that both hear is a real arrival,
     * one that only one hears is more likely its own noise. Left at full trust until the other microphone has shown
     * that it hears some and not others, since on some phones it is deaf or only a copy.
     */
    float[] confirmed(double[] found, byte[] other) {
        float[] trust = new float[found.length / 2];
        java.util.Arrays.fill(trust, 1);
        if (other == null || found.length == 0) return trust;
        float[] v = Glide.standout(other);
        boolean[] heard = new boolean[trust.length];
        for (int k = 0; k < trust.length; k++) {
            int bin = Sonar.bin(found[k * 2]);
            // the two sit a hand's length apart, so the same echo lands within a few steps; hiss rarely stands this high there
            for (int i = Math.max(0, bin - 9); i <= Math.min(v.length - 1, bin + 9); i++) heard[k] |= v[i] >= CLEAR;
            asked++;
            if (heard[k]) agreed++;
        }
        if (asked < 50 || agreed < asked * 0.3 || agreed > asked * 0.95) return trust;
        for (int k = 0; k < trust.length; k++) if (!heard[k]) trust[k] = 0.5f;
        return trust;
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
