package site.referralmarket.liminalmap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RadioLapTest {
    /** Three laps of a 6 by 4 metre loop, with the same magnetic bumps at the same places each time. */
    private static Laps walk(Laps.Radio radio) {
        Laps laps = new Laps();
        laps.radio = radio;
        double along = 0;
        for (int i = 0; i < 180; i++) {
            double at = along % 20, heading = at < 6 ? 0 : at < 10 ? Math.PI / 2 : at < 16 ? Math.PI : -Math.PI / 2;
            laps.step(heading, 0.5, new double[]{45 + 12 * Math.sin(at * 2.1) + 6 * Math.sin(at * 0.9 + 1), 20 + 8 * Math.cos(at * 1.7)}, false);
            along += 0.5;
        }
        return laps;
    }

    @Test public void signalsThatClashKeepAMagneticLookAlikeFromJoiningTwoPlaces() {
        assertTrue(walk((a, b) -> Double.NaN).matches.size() > 0);
        assertEquals(0, walk((a, b) -> 20).matches.size());
        assertTrue(walk((a, b) -> 3).matches.size() > 0);
    }

    @Test public void signalsAreComparedAfterTakingOffWhatDimsThemAll() {
        Mapper mapper = new Mapper();
        String[] names = {"a", "b", "c", "d", "e"};
        int[] here = {-50, -60, -70, -80, -55}, there = {-80, -55, -50, -60, -75};
        long ms = 0;
        for (int place = 0; place < 3; place++) {
            for (int i = 0; i < names.length; i++) {
                int strength = place == 0 ? here[i] : place == 1 ? there[i] : here[i] - 9; // the third is the first again, from a pocket
                mapper.line(Mapper.device(ms += 100, "W", names[i], strength, ""));
            }
            for (int s = 0; s < 30; s++) mapper.line(Mapper.step(ms += 600, 0, 0.6));
        }
        assertTrue(mapper.unlike(0, 30) > 10);
        assertEquals(0, mapper.unlike(0, 60), 0.01);
        assertTrue(Double.isNaN(mapper.unlike(0, 200)));
    }
}
