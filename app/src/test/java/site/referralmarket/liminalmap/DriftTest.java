package site.referralmarket.liminalmap;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Does knowing the distance to a phone that stays put keep a drifting walk in place? */
public class DriftTest {
    /** Laps of a room with a little furniture to step round, with steps that turn and stretch wrong. Returns the typical error. */
    private double walk(long seed, boolean ranged, double bounced) {
        Random r = new Random(seed);
        Laps laps = new Laps();
        double[][] corners = {{0, 0}, {5, 0}, {5, 1.8}, {3, 2.2}, {4.6, 3.8}, {0, 3.5}};
        double[] stay = {2.2, 1.1};
        List<double[]> truth = new ArrayList<>(), ranges = new ArrayList<>();
        truth.add(corners[0]);
        double x = 0, y = 0, drift = Math.toRadians((r.nextDouble() - 0.5) * 2.4), off = 0, longer = 1 + (r.nextDouble() - 0.5) * 0.2;
        for (int lap = 0; lap < 4; lap++) {
            for (int c = 1; c <= corners.length; c++) {
                double[] to = corners[c % corners.length];
                int steps = (int) Math.ceil(Math.hypot(to[0] - x, to[1] - y) / 0.65);
                double fx = x, fy = y;
                for (int s = 1; s <= steps; s++) {
                    double nx = fx + (to[0] - fx) * s / steps, ny = fy + (to[1] - fy) * s / steps;
                    off += drift + r.nextGaussian() * 0.01;
                    laps.step(Math.atan2(ny - y, nx - x) + off, Math.hypot(nx - x, ny - y) * longer, null, false);
                    x = nx; y = ny;
                    truth.add(new double[]{x, y});
                    if (ranged && laps.count() % 2 == 0) {
                        double d = Math.hypot(x - stay[0], y - stay[1]) + r.nextGaussian() * 0.1;
                        if (r.nextDouble() < bounced) d += 1 + r.nextDouble();
                        ranges.add(new double[]{laps.count(), 0, 0, d, 1});
                        if (ranges.size() % 6 == 0) laps.ranges(ranges);
                    }
                }
            }
        }
        double sum = 0;
        for (int i = 0; i < truth.size(); i++) sum += Math.hypot(laps.place(i)[0] - truth.get(i)[0], laps.place(i)[1] - truth.get(i)[1]);
        return sum / truth.size();
    }

    @Test public void distancesHoldADriftingWalkInPlace() {
        double without = 0, with = 0, noisy = 0, worst = 0;
        for (int seed = 0; seed < 12; seed++) {
            double a = walk(seed, false, 0), b = walk(seed, true, 0), c = walk(seed, true, 0.15);
            System.out.printf("seed %d: %.2f m off without, %.2f with, %.2f with some bounced%n", seed, a, b, c);
            without += a / 12; with += b / 12; noisy += c / 12; worst = Math.max(worst, c - a);
        }
        System.out.printf("typical: %.2f without, %.2f with, %.2f bounced, worst change %.2f%n", without, with, noisy, worst);
        assertTrue(with < without * 0.75);
        assertTrue(noisy < without * 0.82);
        assertTrue(worst < 0.6);
    }
}
