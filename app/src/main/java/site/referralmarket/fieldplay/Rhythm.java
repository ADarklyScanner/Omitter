package site.referralmarket.fieldplay;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Looks for the outputs' own on-and-off beat in a reading. Far too small to notice on any one pulse, an effect
 * that keeps time with them adds up over minutes, while everything else averages away. No Android in it, so
 * every build checks it.
 */
final class Rhythm {
    static final long BLOCK_MS = 8000;
    static final int BLOCKS = 8; // fewer than this and luck can look like a beat
    private static final long GAP_MS = 1000, LEAST_PERIOD_MS = 500; // read ten times a second, anything faster is lost
    private static final double BY_LUCK = 0.0005;

    /** One reading against one beat. */
    static final class Series {
        private final long period, block;
        private final double[][] xx = new double[4][4];
        private final double[] xy = new double[4];
        private long from = -1, last;
        private int samples, blocks, cycles;
        private double mx, my, sxx, syy, sxy;

        Series(long period, long block) {
            this.period = period;
            this.block = block;
        }

        /** since: how long the beat has been going. */
        void add(long since, float value) {
            if (from >= 0 && (since < last || since - last > GAP_MS)) cut();
            if (from < 0) from = since;
            last = since;
            double turn = 2 * Math.PI * (since % period) / period;
            double[] x = {1, (since - from) / 1000.0, Math.cos(turn), Math.sin(turn)};
            for (int i = 0; i < 4; i++) {
                for (int j = 0; j < 4; j++) xx[i][j] += x[i] * x[j];
                xy[i] += x[i] * value;
            }
            samples++;
            if (since - from >= block) cut();
        }

        /** The stretch so far, if long enough to count: a level, a drift and the beat are fitted to it. */
        void cut() {
            if (from >= 0 && last - from >= block * 3 / 4 && samples >= 16) {
                double[] fit = solve();
                if (fit != null) {
                    blocks++;
                    cycles += (int) Math.round((last - from) / (double) period);
                    double dx = fit[2] - mx, dy = fit[3] - my;
                    mx += dx / blocks;
                    my += dy / blocks;
                    sxx += dx * (fit[2] - mx);
                    syy += dy * (fit[3] - my);
                    sxy += dx * (fit[3] - my);
                }
            }
            from = -1;
            samples = 0;
            for (double[] row : xx) java.util.Arrays.fill(row, 0);
            java.util.Arrays.fill(xy, 0);
        }

        private double[] solve() {
            double[][] m = new double[4][5];
            for (int i = 0; i < 4; i++) {
                System.arraycopy(xx[i], 0, m[i], 0, 4);
                m[i][4] = xy[i];
            }
            for (int c = 0; c < 4; c++) {
                int best = c;
                for (int r = c + 1; r < 4; r++) if (Math.abs(m[r][c]) > Math.abs(m[best][c])) best = r;
                if (Math.abs(m[best][c]) < 1e-9) return null;
                double[] swap = m[c];
                m[c] = m[best];
                m[best] = swap;
                for (int r = 0; r < 4; r++) {
                    if (r == c) continue;
                    double k = m[r][c] / m[c][c];
                    for (int j = c; j < 5; j++) m[r][j] -= k * m[c][j];
                }
            }
            double[] out = new double[4];
            for (int i = 0; i < 4; i++) out[i] = m[i][4] / m[i][i];
            return out;
        }

        /** How far the reading moves between off and on. */
        double size() { return Math.hypot(mx, my) * Math.PI / 2; }

        int cycles() { return cycles; }

        /**
         * True when the stretches agree on a beat far better than chance would. least: a swing smaller than
         * this is not worth a mention however regular it is.
         */
        boolean follows(double least) {
            if (blocks < BLOCKS || size() < least) return false;
            double ridge = least * least / 100 + 1e-12;
            double a = sxx / (blocks - 1) + ridge, b = syy / (blocks - 1) + ridge, c = sxy / (blocks - 1);
            double det = a * b - c * c;
            if (det <= 0) return false;
            double t2 = blocks * (mx * mx * b - 2 * mx * my * c + my * my * a) / det; // Hotelling's test
            return Math.pow(1 + t2 / (blocks - 1), -(blocks - 2) / 2.0) < BY_LUCK;
        }
    }

    /** A reading found keeping time. */
    static final class Found {
        final String reading, outputs, unit;
        final double size;
        final int cycles;
        final long period;

        Found(String reading, String outputs, String unit, double size, int cycles, long period) {
            this.reading = reading;
            this.outputs = outputs;
            this.unit = unit;
            this.size = size;
            this.cycles = cycles;
            this.period = period;
        }

        String line() {
            return "In time with " + outputs + ": " + reading + " by about " + Rules.number((float) size)
                    + (unit.isEmpty() ? "" : " " + unit) + " (" + cycles + " cycles of "
                    + String.format(Locale.US, "%.1f", period / 1000.0) + " s)";
        }
    }

    private static final class Held {
        String reading, outputs, unit;
        double least;
        long period;
        Series series;
    }

    private final Map<String, Held> held = new LinkedHashMap<>();
    private final long block;

    Rhythm() { this(BLOCK_MS); }

    Rhythm(long block) { this.block = block; }

    /** One look at one reading while something is pulsing. floor: what counts as a real change of it. */
    void add(String reading, String unit, float floor, String outputs, long period, long since, float value) {
        if (period < LEAST_PERIOD_MS || Float.isNaN(value)) return;
        String key = reading + "\t" + outputs + "\t" + period;
        Held h = held.get(key);
        if (h == null) {
            if (held.size() >= 2000) return;
            held.put(key, h = new Held());
            h.reading = reading;
            h.outputs = outputs;
            h.unit = unit;
            h.period = period;
            h.least = floor / 20.0;
            h.series = new Series(period, Math.max(block, period * 4));
        }
        h.series.add(since, value);
    }

    List<Found> found() {
        List<Found> out = new ArrayList<>();
        for (Held h : held.values()) {
            if (h.series.follows(h.least))
                out.add(new Found(h.reading, h.outputs, h.unit, h.series.size(), h.series.cycles(), h.period));
        }
        return out;
    }

    void clear() { held.clear(); }
}
