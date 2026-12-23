package site.referralmarket.liminalmap;

import java.util.ArrayList;
import java.util.List;

/** Picks real echoes out of one ping. An echo counts only if the ping before had it too. */
final class Echoes {
    private static final int NEAREST = Sonar.bin(0.5), BODY = Sonar.bin(0.85), KEEP = 3;
    private final double[] body = new double[BODY]; // what always echoes this close: the person holding the phone
    private double[] before = new double[0], older = new double[0];

    /** Pairs of distance in metres and loudness with distance evened out. moving: the phone is turning or walking, so anything that stays put is attached to it. */
    double[] pick(byte[] profile, boolean moving) {
        double[] v = new double[profile.length];
        for (int i = 0; i < v.length; i++) {
            v[i] = Sonar.unpack(profile[i]);
            if (i < BODY) {
                double heard = v[i];
                v[i] = Math.max(0, v[i] - 1.4 * body[i]);
                if (moving) body[i] += (heard - body[i]) * 0.03;
            }
        }
        double[] tail = java.util.Arrays.copyOfRange(v, v.length - 60, v.length);
        java.util.Arrays.sort(tail);
        double noise = tail[tail.length / 2], strongest = 0;
        for (int i = NEAREST; i < v.length; i++) strongest = Math.max(strongest, v[i] * i);
        List<Double> now = new ArrayList<>();
        for (int i = NEAREST; i < v.length - 1 && now.size() < 5; i++) {
            if (v[i] < noise * 4 || v[i] * i < strongest * 0.3) continue; // far echoes are fainter, so distance counts
            boolean top = true;
            for (int j = Math.max(NEAREST, i - 6); j <= Math.min(v.length - 1, i + 6); j++) top &= v[j] < v[i] || j == i || v[j] == v[i] && j > i;
            if (top) now.add(Sonar.metres(i));
        }
        double[] found = new double[now.size() * 2];
        int n = 0;
        for (double r : now) {
            if (n >= KEEP * 2 || !near(before, r) && !near(older, r)) continue;
            found[n++] = r;
            found[n++] = v[Math.min(v.length - 1, Sonar.bin(r + 0.001))] * r;
        }
        older = before;
        before = new double[now.size()];
        for (int i = 0; i < before.length; i++) before[i] = now.get(i);
        return java.util.Arrays.copyOf(found, n);
    }

    private static boolean near(double[] list, double r) {
        for (double x : list) if (Math.abs(x - r) < 0.15) return true;
        return false;
    }
}
