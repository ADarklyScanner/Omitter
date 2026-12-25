package site.referralmarket.liminalmap;

import java.util.Arrays;

/**
 * Wi-Fi's idea of the distance to the other phone is off by a few feet, partly by a fixed amount that belongs to
 * the pair of phones. Whenever a chirp has just measured the same distance properly, the difference is noted and
 * taken off what Wi-Fi says from then on, including where chirps can't reach.
 */
final class Rough {
    private static final long TOGETHER = 2000; // readings this close in time are of the same distance
    private static final int KEPT = 15, SMOOTH = 5;

    private final double[] off = new double[KEPT], last = new double[SMOOTH];
    private final long[] lastAt = new long[SMOOTH];
    private int offs, lasts;
    private double chirped;
    private long chirpedAt = Long.MIN_VALUE;

    /** A distance measured by chirps. */
    void chirp(double metres, long at) {
        chirped = metres;
        chirpedAt = at;
    }

    /** A distance by Wi-Fi as it came. Returns it with the usual error taken off, never below zero. */
    double wifi(double metres, long at) {
        if (chirpedAt != Long.MIN_VALUE && at - chirpedAt <= TOGETHER) off[offs++ % KEPT] = metres - chirped;
        double right = Math.max(0, metres - bias());
        last[lasts % SMOOTH] = right;
        lastAt[lasts++ % SMOOTH] = at;
        return right;
    }

    /** How much too far Wi-Fi reads; nothing until chirps and Wi-Fi have agreed on a few. */
    double bias() {
        int n = Math.min(offs, KEPT);
        return n < 3 ? 0 : middle(Arrays.copyOf(off, n));
    }

    /** The middle of the last few seconds' readings, or NaN if there are none. */
    double now(long at) {
        double[] fresh = new double[SMOOTH];
        int n = 0;
        for (int i = 0; i < Math.min(lasts, SMOOTH); i++) if (at - lastAt[i] <= 6000) fresh[n++] = last[i];
        return n == 0 ? Double.NaN : middle(Arrays.copyOf(fresh, n));
    }

    private static double middle(double[] values) {
        Arrays.sort(values);
        int n = values.length;
        return (values[(n - 1) / 2] + values[n / 2]) / 2;
    }
}
