package site.referralmarket.liminalmap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Locale;
import java.util.function.DoubleUnaryOperator;

import org.junit.Test;

public class StoreyTest {
    private final Storey s = new Storey();

    /** A minute of pressure ten times a second, after some walking. lift: the push of one setting off and stopping. */
    private double after(DoubleUnaryOperator height, boolean steps, int lift) {
        double floor = 0;
        for (int i = 1; i <= 600; i++) {
            double t = i / 10.0, up = lift * (t > 20 && t < 22 ? 0.6 : t > 33 && t < 35 ? -0.6 : 0);
            s.push(i * 100, up + 0.12); // a phone that always reads a little high
            floor = s.add(i * 100, height.applyAsDouble(t), i > 100, steps || i < 120);
        }
        return floor;
    }

    private static double ramp(double t, double from, double to, double metres) {
        return t < from ? 0 : t > to ? metres : metres * (t - from) / (to - from);
    }

    @Test public void aLiftDownCountsWithoutSteps() {
        assertEquals(-15, after(t -> ramp(t, 20, 35, -15), false, -1), 1);
        assertTrue(s.lifted());
    }

    @Test public void aLiftUpCounts() {
        assertEquals(12, after(t -> ramp(t, 20, 35, 12), false, 1), 1);
    }

    /** One phone's pressure once fell fourteen floors' worth of metres while it sat on a counter. */
    @Test public void pressureAloneDoesNot() {
        assertEquals(0, after(t -> ramp(t, 20, 35, -14), false, 0), 0.5);
        assertFalse(s.lifted());
    }

    @Test public void stairsCount() {
        assertEquals(3, after(t -> ramp(t, 20, 30, 3), true, 0), 0.5);
        assertFalse(s.lifted());
    }

    @Test public void theCameraDoesNotOverruleALift() {
        Mapper m = new Mapper();
        for (int i = 1; i <= 200; i++) {
            // walking along after a lift while the camera thinks it is climbing
            if (i == 10) m.line(Mapper.floor(i * 100, -15, true));
            m.line(String.format(Locale.US, "C\t%d\t%.3f\t0.000\t%.3f", i * 100, i * 0.1, i < 50 ? 0 : (i - 50) * 0.15));
        }
        float[] path = m.picture(true).path;
        assertEquals(-15, path[path.length - 1], 0.01);
    }
}
