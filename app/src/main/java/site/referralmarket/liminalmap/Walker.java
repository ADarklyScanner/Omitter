package site.referralmarket.liminalmap;

/** Turns shaking into steps and turning into a direction. World axes: z is up, the rest is wherever the phone started. */
final class Walker {
    interface Listener { void step(long ms, double heading, double length); }

    private final Listener listener;
    private boolean pocket;
    private double smooth, high, low, turn, offset, heading, gravity = 9.81;
    private boolean rising, haveTurn, haveHeading;
    private float[] last;
    private long lastAccel, lastStep, settleAt;
    private int streak;
    private final long[] heldAt = new long[4];
    private final double[] heldLength = new double[4];
    // A footfall carries the phone up and down a couple of centimetres. A jerk that only shakes it can be just as
    // sharp, but is over too soon to take it anywhere, so each step waits half a second for its height to be seen.
    private static final int BINS = 64, BIN = 40, AROUND = 500;
    private static final double LEAST = 0.009; // metres
    private final double[] sum = new double[BINS];
    private final int[] count = new int[BINS];
    private final long[] bin = new long[BINS];
    private final java.util.ArrayDeque<double[]> waiting = new java.util.ArrayDeque<>(); // time, heading, length
    // the last second or so of directions, so arm and leg swing average out
    private static final int HISTORY = 128;
    private final long[] when = new long[HISTORY];
    private final double[] east = new double[HISTORY], north = new double[HISTORY], turns = new double[HISTORY];
    private int next;
    private double turning;

    Walker(Listener listener) { this.listener = listener; }

    boolean moving(long ms) { return turning > 0.25 || ms - lastStep < 1000; }

    /** Turning round in earnest, more than a hand holding still does. */
    boolean swinging() { return turning > 0.5; }

    double heading() { return heading; }

    /** In a pocket the phone no longer points where the person goes, so only its turning counts. */
    void pocket(boolean in, long ms) {
        if (in == pocket) return;
        pocket = in;
        streak = 0;
        settleAt = ms + 1500;
    }

    /** r is Android's rotation matrix, phone to world. */
    void rotation(long ms, float[] r) {
        if (last != null) {
            // how much of the change was turning around the vertical
            double xx = r[0] * last[0] + r[1] * last[1] + r[2] * last[2], yy = r[3] * last[3] + r[4] * last[4] + r[5] * last[5];
            double yx = r[3] * last[0] + r[4] * last[1] + r[5] * last[2], xy = r[0] * last[3] + r[1] * last[4] + r[2] * last[5];
            double d = Math.atan2(yx - xy, xx + yy);
            turn += d;
        }
        last = r.clone();
        haveTurn = true;
        int before = (next + HISTORY - 1) % HISTORY;
        if (when[before] != 0 && ms - when[before] < 15) return; // about 60 a second is plenty
        when[next] = ms;
        east[next] = -r[1]; // the charging port end
        north[next] = -r[4];
        turns[next] = turn;
        next = (next + 1) % HISTORY;
        double from = turn;
        for (int i = 0; i < HISTORY; i++) if (when[i] != 0 && ms - when[i] < 500 && ms - when[i] > 400) from = turns[i];
        turning = Math.abs(turn - from) / 0.45;
    }

    private void aim(long ms) {
        double e = 0, n = 0, t = 0;
        int count = 0;
        for (int i = 0; i < HISTORY; i++) {
            if (when[i] == 0 || ms - when[i] > 1100) continue;
            e += east[i]; n += north[i]; t += turns[i];
            count++;
        }
        if (count == 0) return;
        if (pocket) {
            if (ms < settleAt || !haveHeading) { offset = heading - t / count; haveHeading = true; }
            heading = t / count + offset;
        } else if (Math.hypot(e, n) / count > 0.4) { // not pointing at the floor or the ceiling
            heading = Math.atan2(n, e);
            haveHeading = true;
        }
    }

    /** up is acceleration along the vertical, gravity included. */
    void accel(long ms, double up) {
        double dt = lastAccel == 0 ? 0.02 : Math.min(0.1, (ms - lastAccel) / 1000.0);
        lastAccel = ms;
        long b = ms / BIN;
        int slot = (int) (b % BINS);
        if (bin[slot] != b) { bin[slot] = b; sum[slot] = 0; count[slot] = 0; }
        sum[slot] += up;
        count[slot]++;
        while (!waiting.isEmpty() && ms - waiting.peek()[0] >= AROUND) {
            double[] s = waiting.poll();
            if (height((long) s[0]) >= LEAST) listener.step((long) s[0], s[1], s[2]);
        }
        gravity += (up - gravity) * Math.min(1, dt / 4);
        smooth += (up - gravity - smooth) * Math.min(1, dt / 0.05);
        if (smooth > high) high = smooth;
        if (smooth < low) low = smooth;
        if (!rising && smooth > low + 1.1 && low < -0.35) { rising = true; high = smooth; }
        if (rising && smooth < high - 1.1 && high > 0.45) { // one full bounce
            rising = false;
            double bounce = high - low;
            low = smooth;
            bounce(ms, bounce);
        }
        if (ms - lastStep > 1500) { high *= 0.98; low *= 0.98; }
    }

    private void bounce(long ms, double size) {
        long gap = ms - lastStep;
        if (gap < 280) return;
        if (gap > 1400) streak = 0;
        lastStep = ms;
        if (!haveTurn || !pocket && turning > 1.3) { streak = 0; return; } // sweeping an arm around, not walking
        aim(ms);
        double length = Math.max(0.35, Math.min(0.95, (pocket ? 0.40 : 0.44) * Math.pow(size, 0.25)));
        if (streak < 2) { // a single bump is not walking; two in a row are, so a move of a few feet counts
            heldAt[streak] = ms;
            heldLength[streak++] = length;
            if (streak == 2) for (int i = 0; i < 2; i++) waiting.add(new double[]{heldAt[i], heading, heldLength[i]});
            return;
        }
        waiting.add(new double[]{ms, heading, length});
    }

    /** How far up and down the phone went in the half second either side. */
    private double height(long ms) {
        double[] up = new double[2 * AROUND / BIN + 1];
        int n = 0;
        for (long b = (ms - AROUND) / BIN; b <= (ms + AROUND) / BIN && n < up.length; b++) {
            int slot = (int) (Math.max(0, b) % BINS);
            if (bin[slot] == b && count[slot] > 0) up[n++] = sum[slot] / count[slot];
        }
        if (n < 8) return LEAST; // too little to judge by
        // shaking to speed to height, each time taking out the steady slide that adding up leaves behind
        double[] speed = level(added(level(up, n, false), n), n, true);
        double[] rise = level(added(speed, n), n, true);
        double low = rise[0], high = rise[0];
        for (int i = 1; i < n; i++) { low = Math.min(low, rise[i]); high = Math.max(high, rise[i]); }
        return high - low;
    }

    private static double[] added(double[] v, int n) {
        double[] out = new double[n];
        double total = 0;
        for (int i = 0; i < n; i++) out[i] = total += v[i] * BIN / 1000.0;
        return out;
    }

    /** Takes off the average, or the straight line that fits best. */
    private static double[] level(double[] v, int n, boolean slope) {
        double mean = 0, across = 0, both = 0, middle = (n - 1) / 2.0;
        for (int i = 0; i < n; i++) mean += v[i] / n;
        if (slope) for (int i = 0; i < n; i++) { across += (i - middle) * (i - middle); both += (i - middle) * (v[i] - mean); }
        double[] out = new double[n];
        for (int i = 0; i < n; i++) out[i] = v[i] - mean - (slope ? both / across * (i - middle) : 0);
        return out;
    }
}
