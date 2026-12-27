package site.referralmarket.liminalmap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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

    /** Two laps of a 10 by 6 metre loop on the camera, which is lost before the second and comes back facing a bit wrong. */
    private static double lapsApart(int degrees, boolean told) {
        Laps laps = new Laps();
        double[] side = {10, 6, 10, 6};
        for (int lap = 0; lap < 2; lap++) {
            if (lap == 1 && told) laps.bend();
            double x = 0, y = 0;
            for (int s = 0; s < 4; s++) {
                double way = s * Math.PI / 2;
                for (double d = 0; d < side[s] - 0.01; d += 0.3) {
                    x += Math.cos(way) * 0.3; y += Math.sin(way) * 0.3;
                    double[] field = {48 + 6 * Math.sin(x * 1.3 + y * 0.4) + 4 * Math.sin(y * 2.1 - x * 0.7), -30 + 5 * Math.cos(x * 0.9 - y * 1.7)};
                    laps.sure(way + Math.toRadians(lap * degrees), 0.3, field);
                }
            }
        }
        int half = laps.count() / 2;
        double apart = 0;
        for (int i = 1; i <= half; i++) {
            double[] one = laps.place(i), two = laps.place(i + half);
            apart += Math.hypot(one[0] - two[0], one[1] - two[1]) / half;
        }
        return apart;
    }

    @Test public void aLapAfterTheCameraComesBackTurnedStillLandsOnTheFirst() {
        for (int degrees : new int[]{0, 20, 40}) assertTrue(degrees + " degrees: " + lapsApart(degrees, true), lapsApart(degrees, true) < 0.3);
        assertTrue("camera steps with nothing lost keep their shape", lapsApart(20, false) > 1);
    }

    @Test public void theSizeTakesInTheWholeWalkAndNotOnlyTheFloorTheCameraSaw() {
        float[] floor = new float[600 * 3], path = new float[100 * 3];
        for (int i = 0; i < 600; i++) { floor[i * 3] = i % 20 * 0.1f; floor[i * 3 + 1] = i / 20 * 0.07f; }
        for (int i = 0; i < 100; i++) path[i * 3] = i * 0.4f;
        Room room = Room.of(new float[0], new float[0], floor, path);
        assertTrue("long " + room.size[0], room.size[0] > 38 && room.size[0] < 41);
        assertTrue("short " + room.size[1], room.size[1] > 1.8 && room.size[1] < 2.3);
    }

    @Test public void theMapHearsThatTheCameraCameBackTurned() {
        Mapper map = new Mapper();
        map.line("B\t100\tlost\t2\t0.10\t0.00\t0.00");
        assertFalse(map.laps.loosened);
        map.line("B\t200\tlost\t-31\t1.10\t0.40\t0.00");
        assertTrue(map.laps.loosened);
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
