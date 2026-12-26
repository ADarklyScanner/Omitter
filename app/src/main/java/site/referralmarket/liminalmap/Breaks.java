package site.referralmarket.liminalmap;

import java.util.ArrayList;
import java.util.List;

/**
 * Finds where the camera lost its place. After that it carries on from the wrong spot, turned and at the wrong height,
 * so what comes before and after are really two maps. Each is fine by itself.
 */
final class Breaks {
    static final long RECENT = 1500;

    /** Whether the camera is only guessing: nobody maps a room at that pace. Swinging the phone around may look fast for a moment. Takes time, x, y for each spot up to i. */
    static boolean guessing(List<double[]> spots, int i) {
        double[] now = spots.get(i);
        for (int j = i - 1; j >= 0; j--) {
            double[] then = spots.get(j);
            double t = (now[0] - then[0]) / 1000;
            if (t > RECENT / 1000.0) return false;
            if (t >= 0.3 && Math.hypot(now[1] - then[1], now[2] - then[2]) > (t < 1.2 ? 2.5 : 1.8) * t) return true;
        }
        return false;
    }

    /**
     * Where the walk carries on once the camera is back, given the spot it was last sure of, the spot it says now and
     * what was walked by steps in between. A camera that came back turned, or still standing where it froze, has lost
     * the ground that was walked, so the steps are believed over it.
     */
    static float[] resume(boolean turned, float[] last, float[] now, double walkedX, double walkedY) {
        boolean froze = Math.hypot(now[0] - last[0], now[1] - last[1]) < 0.3 && Math.hypot(walkedX, walkedY) > 1;
        if (!turned && !froze) return new float[]{now[0], now[1]};
        return new float[]{(float) (last[0] + walkedX), (float) (last[1] + walkedY)};
    }

    private static final long GAP = 700, LONG = 20000;
    private static final double FAR = 8;

    private final List<double[]> seen = new ArrayList<>(); // time, x, y
    private final List<Long> pockets = new ArrayList<>();
    private boolean several; // walks put together already, whose clocks start over
    int lost; // how often

    void line(String line) {
        if (line.startsWith("W") || line.startsWith("J\t")) { several = true; return; }
        boolean camera = line.startsWith("C\t");
        if (!camera && !line.startsWith("P\t")) return;
        String[] p = line.split("\t");
        try {
            if (camera) seen.add(new double[]{Long.parseLong(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3])});
            else pockets.add(Long.parseLong(p[1]));
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException ignored) { } // a line cut short
    }

    /** From when to when each good stretch lasts. Empty when there is nothing to split. */
    List<long[]> pieces() {
        List<long[]> all = new ArrayList<>();
        lost = 0;
        if (several || seen.size() < 20) return all;
        int n = seen.size();
        boolean[] wild = new boolean[n];
        for (int i = 0; i < n; i++) {
            if (guessing(seen, i)) for (int k = i; k >= 0 && seen.get(i)[0] - seen.get(k)[0] < RECENT; k--) wild[k] = true;
        }
        int from = -1;
        for (int i = 0; i < n; i++) {
            boolean cut = i > 0 && seen.get(i)[0] - seen.get(i - 1)[0] > GAP && !pocketed(seen.get(i - 1)[0], seen.get(i)[0]) || wild[i];
            if (cut && from >= 0) { lost++; piece(all, from, i - 1); from = -1; }
            if (!wild[i] && from < 0) from = i;
        }
        if (from >= 0) piece(all, from, n - 1);
        if (lost == 0) all.clear();
        return all;
    }

    private boolean pocketed(double from, double to) {
        for (long p : pockets) if (p > from - 3000 && p < to + 3000) return true;
        return false;
    }

    private void piece(List<long[]> all, int from, int to) {
        double far = 0, x = seen.get(from)[1], y = seen.get(from)[2];
        for (int i = from; i <= to; i++) {
            double d = Math.hypot(seen.get(i)[1] - x, seen.get(i)[2] - y);
            if (d > 0.25) { far += d; x = seen.get(i)[1]; y = seen.get(i)[2]; }
        }
        long a = (long) seen.get(from)[0], b = (long) seen.get(to)[0];
        if (far >= FAR && b - a >= LONG) all.add(new long[]{a, b, Math.round(far * 100)});
    }

    /** Whether a line belongs to a piece. Lines without a time go with all of them. */
    static boolean in(String line, long[] piece) {
        if (line.length() < 3 || line.charAt(1) != '\t' || "SZPEMDCGABVK".indexOf(line.charAt(0)) < 0) return true;
        int end = line.indexOf('\t', 2);
        try {
            long t = Long.parseLong(end < 0 ? line.substring(2) : line.substring(2, end));
            return t >= piece[0] - 100 && t <= piece[1] + 100;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
