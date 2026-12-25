package site.referralmarket.liminalmap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Finds walls by laying chirps over each other. One chirp only says that something is a certain distance off, anywhere
 * along an arc. Once the camera says exactly where each was heard, the arcs all cross where a wall really is.
 */
final class Overlay {
    static final double TIP = 0.08; // the speaker is this far ahead of the middle of the phone
    private static final double CELL = 0.08, FAR = 4.5, NEAR = 0.45, WIDE = Math.cos(Math.toRadians(55));
    private static final double SPOT = 0.4; // chirps from closer together than this count as one viewpoint
    private static final float SHARE = 0.6f; // of the clearest wall's score, to be drawn at all

    static final class Chirp {
        final double x, y, z, ax, ay;
        final float[] loud;
        Chirp(double x, double y, double z, double ax, double ay, float[] loud) { this.x = x; this.y = y; this.z = z; this.ax = ax; this.ay = ay; this.loud = loud; }
    }

    private Overlay() { }

    /** x, y, z and how solid. ground is the floor the camera saw: sound doesn't get far past the room it was made in. */
    static float[] walls(List<Chirp> all, float[] ground) {
        Map<Long, List<Chirp>> views = new HashMap<>();
        Chirp last = null;
        double x1 = 1e9, y1 = 1e9, x2 = -1e9, y2 = -1e9;
        for (Chirp c : all) { // standing still says the same thing over and over
            if (last != null && Math.hypot(c.x - last.x, c.y - last.y) < 0.04 && c.ax * last.ax + c.ay * last.ay > 0.998) continue;
            last = c;
            long turn = (long) Math.floor((Math.atan2(c.ay, c.ax) + Math.PI) / (Math.PI / 3));
            long key = (Math.round(c.x / SPOT) + 4096) << 32 | (Math.round(c.y / SPOT) + 4096) << 12 | (Math.round(c.z / 2.4) + 64) << 4 | turn;
            views.computeIfAbsent(key, k -> new ArrayList<>()).add(c);
            x1 = Math.min(x1, c.x); x2 = Math.max(x2, c.x);
            y1 = Math.min(y1, c.y); y2 = Math.max(y2, c.y);
        }
        x1 -= 3; y1 -= 3; x2 += 3; y2 += 3;
        int w = (int) ((x2 - x1) / CELL) + 1, h = (int) ((y2 - y1) / CELL) + 1;
        if (w > 1200 || h > 1200) return new float[0]; // a hundred metres is no room
        // floors apart, so upstairs does not land on downstairs
        Map<Integer, List<List<Chirp>>> levels = new HashMap<>();
        for (List<Chirp> v : views.values()) levels.computeIfAbsent((int) Math.round((v.get(0).z - 1.2) / 2.4), k -> new ArrayList<>()).add(v);
        List<float[]> out = new ArrayList<>();
        for (List<List<Chirp>> level : levels.values()) level(level, ground, x1, y1, w, h, out);
        float[] flat = new float[out.size() * 4];
        for (int i = 0; i < out.size(); i++) System.arraycopy(out.get(i), 0, flat, i * 4, 4);
        return flat;
    }

    private static void level(List<List<Chirp>> views, float[] ground, double x1, double y1, int w, int h, List<float[]> out) {
        float[] total = new float[w * h], sum = new float[w * h], weight = new float[w * h];
        short[] saw = new short[w * h], agree = new short[w * h];
        int reach = (int) (FAR / CELL);
        double height = 0;
        for (List<Chirp> view : views) {
            int i1 = w, i2 = 0, j1 = h, j2 = 0;
            height += view.get(0).z / views.size();
            for (Chirp c : view) {
                int ci = (int) ((c.x - x1) / CELL), cj = (int) ((c.y - y1) / CELL);
                int a1 = Math.max(0, ci - reach), a2 = Math.min(w - 1, ci + reach), b1 = Math.max(0, cj - reach), b2 = Math.min(h - 1, cj + reach);
                i1 = Math.min(i1, a1); i2 = Math.max(i2, a2); j1 = Math.min(j1, b1); j2 = Math.max(j2, b2);
                for (int j = b1; j <= b2; j++) {
                    double dy = y1 + (j + 0.5) * CELL - c.y;
                    for (int i = a1; i <= a2; i++) {
                        double dx = x1 + (i + 0.5) * CELL - c.x, ahead = dx * c.ax + dy * c.ay;
                        if (ahead <= 0) continue;
                        double r2 = dx * dx + dy * dy;
                        if (r2 < NEAR * NEAR || r2 > FAR * FAR) continue;
                        double r = Math.sqrt(r2), facing = ahead / r;
                        if (facing <= WIDE) continue;
                        float f = (float) ((facing - WIDE) / (1 - WIDE));
                        int bin = Math.min(Sonar.BINS - 2, Math.max(1, Sonar.bin(r)));
                        sum[j * w + i] += f * (c.loud[bin - 1] + c.loud[bin] + c.loud[bin + 1]) / 3;
                        weight[j * w + i] += f;
                    }
                }
            }
            for (int j = j1; j <= j2; j++) {
                for (int i = i1; i <= i2; i++) {
                    int k = j * w + i;
                    if (weight[k] == 0) continue;
                    float m = sum[k] / (weight[k] + 1.5f);
                    total[k] += Math.max(-1, Math.min(5, m)); // no one viewpoint may shout the others down
                    if (weight[k] > 0.5f) saw[k]++;
                    if (m > 1.5f) agree[k]++;
                    sum[k] = weight[k] = 0;
                }
            }
        }
        boolean[] room = room(ground, x1, y1, w, h, views);
        float[] score = new float[w * h];
        for (int k = 0; k < score.length; k++) if (agree[k] >= 3 && room[k]) score[k] = (float) (total[k] / Math.sqrt(saw[k] + 4));
        float[] sorted = score.clone();
        java.util.Arrays.sort(sorted);
        int some = 0;
        while (some < sorted.length && sorted[some] <= 0) some++;
        if (some == sorted.length) return;
        float clear = sorted[(int) (some + (sorted.length - 1 - some) * 0.99)], enough = Math.max(2, clear * SHARE);
        for (int j = 1; j < h - 1; j++) {
            for (int i = 1; i < w - 1; i++) {
                int k = j * w + i;
                if (score[k] < enough) continue;
                // a wall is a ridge: higher than both sides, one way or another
                boolean ridge = score[k] >= score[k - 1] && score[k] >= score[k + 1] || score[k] >= score[k - w] && score[k] >= score[k + w]
                        || score[k] >= score[k - w - 1] && score[k] >= score[k + w + 1] || score[k] >= score[k - w + 1] && score[k] >= score[k + w - 1];
                if (!ridge) continue;
                float solid = Math.min(1, 0.25f + 0.75f * (score[k] - enough) / Math.max(0.1f, clear - enough));
                for (int up = -2; up <= 2; up++) { // heard at about the height it was held
                    out.add(new float[]{(float) (x1 + (i + 0.5) * CELL), (float) (y1 + (j + 0.5) * CELL), (float) (height + up * 0.2), solid});
                }
            }
        }
    }

    /** Within a stride of floor the camera saw, or of where the phone went. */
    private static boolean[] room(float[] ground, double x1, double y1, int w, int h, List<List<Chirp>> views) {
        boolean[] in = new boolean[w * h];
        int grow = (int) (0.45 / CELL);
        for (int i = 0; i + 2 < ground.length; i += 3) mark(in, w, h, (int) ((ground[i] - x1) / CELL), (int) ((ground[i + 1] - y1) / CELL), grow);
        grow = (int) ((ground.length < 300 ? 3 : 0.8) / CELL); // hardly any floor seen: then there is no telling
        for (List<Chirp> v : views) for (Chirp c : v) mark(in, w, h, (int) ((c.x - x1) / CELL), (int) ((c.y - y1) / CELL), grow);
        return in;
    }

    private static void mark(boolean[] in, int w, int h, int x, int y, int grow) {
        for (int j = Math.max(0, y - grow); j <= Math.min(h - 1, y + grow); j++) {
            for (int i = Math.max(0, x - grow); i <= Math.min(w - 1, x + grow); i++) in[j * w + i] = true;
        }
    }
}
