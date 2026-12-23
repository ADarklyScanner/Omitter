package site.referralmarket.liminalmap;

import java.util.List;

/** Guesses where a Bluetooth or Wi-Fi device is from how strong it was in different places. */
final class Locate {
    private Locate() { }

    /** heard: x, y, strength in dBm. Gives x, y and give-or-take in metres, or null when there is too little to go on. */
    static double[] find(List<double[]> heard) {
        // one averaged reading for each half metre, so standing still does not count over and over
        java.util.Map<Long, double[]> spots = new java.util.HashMap<>();
        for (double[] h : heard) {
            long key = Math.round(h[0] * 2) << 32 ^ Math.round(h[1] * 2) & 0xffffffffL;
            double[] s = spots.computeIfAbsent(key, k -> new double[4]);
            s[0] += h[0]; s[1] += h[1]; s[2] += h[2]; s[3]++;
        }
        if (spots.size() < 6) return null;
        double[][] p = new double[spots.size()][];
        int n = 0;
        double x1 = 1e9, y1 = 1e9, x2 = -1e9, y2 = -1e9;
        for (double[] s : spots.values()) {
            p[n] = new double[]{s[0] / s[3], s[1] / s[3], s[2] / s[3]};
            x1 = Math.min(x1, p[n][0]); x2 = Math.max(x2, p[n][0]);
            y1 = Math.min(y1, p[n][1]); y2 = Math.max(y2, p[n][1]);
            n++;
        }
        if (Math.hypot(x2 - x1, y2 - y1) < 2) return null;
        double step = Math.max(0.25, (Math.max(x2 - x1, y2 - y1) + 12) / 80), least = 1e18;
        int w = (int) ((x2 - x1 + 12) / step) + 1, h = (int) ((y2 - y1 + 12) / step) + 1;
        double[] off = new double[w * h];
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                double x = x1 - 6 + i * step, y = y1 - 6 + j * step, mean = 0, sum = 0;
                for (double[] s : p) mean += (s[2] + loss(s, x, y)) / n;
                for (double[] s : p) { double d = s[2] + loss(s, x, y) - mean; sum += d * d; }
                off[j * w + i] = sum;
                least = Math.min(least, sum);
            }
        }
        double noise = Math.max(25, least / n); // walls and bodies move strength around by 5 dB or more
        double all = 0, mx = 0, my = 0, spread = 0;
        for (int pass = 0; pass < 2; pass++) {
            for (int j = 0; j < h; j++) {
                for (int i = 0; i < w; i++) {
                    double x = x1 - 6 + i * step, y = y1 - 6 + j * step, k = Math.exp((least - off[j * w + i]) / (2 * noise * 1.5));
                    if (pass == 0) { all += k; mx += k * x; my += k * y; }
                    else spread += k * ((x - mx) * (x - mx) + (y - my) * (y - my));
                }
            }
            if (pass == 0) { mx /= all; my /= all; }
        }
        return new double[]{mx, my, Math.max(0.5, Math.sqrt(spread / all))};
    }

    private static double loss(double[] s, double x, double y) {
        return 10 * Math.log10(Math.max(0.25, (s[0] - x) * (s[0] - x) + (s[1] - y) * (s[1] - y)));
    }
}
