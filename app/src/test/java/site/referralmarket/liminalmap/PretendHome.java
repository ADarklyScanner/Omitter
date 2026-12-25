package site.referralmarket.liminalmap;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** A made-up home with echoes, a bent magnetic field and a person who walks unevenly. For tests only. */
final class PretendHome {
    /** x1, y1, z1, x2, y2, z2: solid blocks and walls. */
    final double[][] blocks;
    final double[][] iron; // x, y, z, pull in every direction
    final Random random;
    PretendHome(long seed, double[][] blocks) {
        random = new Random(seed);
        this.blocks = blocks;
        iron = new double[14][];
        Random r = new Random(5);
        for (int i = 0; i < iron.length; i++) {
            iron[i] = new double[]{r.nextDouble() * 9 - 0.5, r.nextDouble() * 7 - 0.5, r.nextDouble() * 1.6,
                    r.nextGaussian() * 14, r.nextGaussian() * 14, r.nextGaussian() * 14};
        }
    }

    static double[][] room(double w, double d, double h) {
        double t = 0.1;
        return new double[][]{{-t, -t, 0, 0, d + t, h}, {w, -t, 0, w + t, d + t, h}, {-t, -t, 0, w + t, 0, h}, {-t, d, 0, w + t, d + t, h},
                {0, 0, -t, w, d, 0}, {0, 0, h, w, d, h + t}};
    }

    double[] appliance; // x, y, z of something that hums

    double hum(double[] at) {
        if (appliance == null) return 0.3;
        double r2 = 0.1;
        for (int i = 0; i < 3; i++) r2 += (at[i] - appliance[i]) * (at[i] - appliance[i]);
        return 0.3 + 2 / Math.pow(r2, 1.2);
    }

    /** Strength and upward part. */
    double[] field(double x, double y, double z) {
        double bx = 0, by = 22, bz = -43;
        for (double[] m : iron) {
            double dx = x - m[0], dy = y - m[1], dz = z - m[2], r2 = dx * dx + dy * dy + dz * dz + 0.15, r = Math.sqrt(r2);
            double dot = (m[3] * dx + m[4] * dy + m[5] * dz) / r;
            bx += (3 * dot * dx / r - m[3]) / (r2 * r);
            by += (3 * dot * dy / r - m[4]) / (r2 * r);
            bz += (3 * dot * dz / r - m[5]) / (r2 * r);
        }
        return new double[]{Math.sqrt(bx * bx + by * by + bz * bz), bz};
    }

    /** The nearest point of each block, if it faces the phone: distance and direction. */
    private List<double[]> answers(double[] at) {
        List<double[]> list = new ArrayList<>();
        for (double[] b : blocks) {
            double x = Math.max(b[0], Math.min(b[3], at[0])), y = Math.max(b[1], Math.min(b[4], at[1])), z = Math.max(b[2], Math.min(b[5], at[2]));
            double dx = x - at[0], dy = y - at[1], dz = z - at[2], r = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (r < 0.05 || hidden(at, x, y, z, b)) continue;
            int faces = (x > b[0] && x < b[3] ? 1 : 0) + (y > b[1] && y < b[4] ? 1 : 0) + (z > b[2] && z < b[5] ? 1 : 0);
            list.add(new double[]{r, dx / r, dy / r, dz / r, faces == 2 ? 1 : faces == 1 ? 0.3 : 0.1}); // edges and corners answer weakly
        }
        return list;
    }

    private boolean hidden(double[] at, double x, double y, double z, double[] self) {
        for (double[] b : blocks) {
            if (b == self) continue;
            for (double f = 0.05; f < 0.97; f += 0.05) {
                double px = at[0] + (x - at[0]) * f, py = at[1] + (y - at[1]) * f, pz = at[2] + (z - at[2]) * f;
                if (px > b[0] && px < b[3] && py > b[1] && py < b[4] && pz > b[2] && pz < b[5]) return true;
            }
        }
        return false;
    }

    /** What the microphone would pick up for one chirp: straight from the speaker, off the person, off the room, plus noise. */
    short[] hear(Chirp chirp, double[] at, float[] aim, double hiss) {
        double[] s = new double[Chirp.PERIOD];
        int start = 300;
        add(s, chirp, start, 9000);
        add(s, chirp, start + delay(0.42 + random.nextGaussian() * 0.01), 60);
        for (double[] a : answers(at)) {
            double cos = a[1] * aim[0] + a[2] * aim[1] + a[3] * aim[2];
            double loud = 9000 * 0.012 / a[0] * a[4] * Math.pow(Math.max(0.05, 0.5 + 0.5 * cos), 3) * (0.6 + 0.6 * random.nextDouble());
            add(s, chirp, start + delay(a[0] + random.nextGaussian() * 0.006), loud);
            for (double[] b : answers(at)) add(s, chirp, start + delay(a[0] + b[0] + 0.3), loud * 0.12 * b[4]); // twice around
        }
        short[] out = new short[s.length];
        for (int i = 0; i < s.length; i++) {
            double reverb = i > start + 300 ? 14 * Math.exp(-(i - start) / 6000.0) : 0;
            out[i] = (short) Math.max(-32768, Math.min(32767, s[i] + random.nextGaussian() * (hiss + reverb)));
        }
        return out;
    }

    /** Where a look in one direction lands, or null when nothing is close enough. */
    double[] look(double[] at, double dx, double dy, double dz) {
        for (double r = 0.3; r < 5; r += 0.02) {
            double x = at[0] + dx * r, y = at[1] + dy * r, z = at[2] + dz * r;
            for (double[] b : blocks) if (x > b[0] && x < b[3] && y > b[1] && y < b[4] && z > b[2] && z < b[5]) return new double[]{x, y, z};
        }
        return null;
    }

    private static double delay(double metres) { return metres * 2 / 343 * Chirp.RATE; }

    private void add(double[] s, Chirp c, double at, double loud) {
        int whole = (int) at;
        double part = at - whole;
        for (int i = 0; i < Chirp.LENGTH && whole + i + 1 < s.length; i++) {
            s[whole + i] += c.cos[i] * loud * (1 - part);
            s[whole + i + 1] += c.cos[i] * loud * part;
        }
    }
}
