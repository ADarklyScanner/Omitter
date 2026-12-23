package site.referralmarket.liminalmap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GuideTest {
    /** Charging end pointing forward (+y), tipped up by pitch, then rolled about that axis. 0 roll is screen up. */
    private static float[] pose(double pitch, double roll) {
        double p = Math.toRadians(pitch), r = Math.toRadians(roll);
        double[] end = {0, Math.cos(p), Math.sin(p)}, down = {0, Math.sin(p), -Math.cos(p)};
        double[] back = {Math.sin(r), down[1] * Math.cos(r), down[2] * Math.cos(r)};
        return new float[]{(float) end[0], (float) end[1], (float) end[2], (float) back[0], (float) back[1], (float) back[2]};
    }

    @Test public void levelAndHalfRolledIsGreenEitherWay() {
        assertTrue(Hold.good(pose(0, 45), true, false));
        assertTrue(Hold.good(pose(0, -45), true, false));
        assertTrue(Hold.good(pose(10, 45), true, false));
    }

    @Test public void flatOrPointedUpIsNot() {
        assertFalse(Hold.good(pose(0, 0), true, false)); // the camera sees only floor
        assertFalse(Hold.good(pose(45, 0), true, false)); // the chirps go to the ceiling
        assertFalse(Hold.good(pose(0, 90), true, false));
        assertTrue(Hold.good(pose(0, 0), false, false)); // without the camera the roll is up to them
    }

    @Test public void theTargetIsItselfGreenAndOnTheSideItLeans() {
        for (double roll : new double[]{-80, -10, 0, 10, 80}) for (boolean camera : new boolean[]{true, false}) {
            float[] best = Hold.best(pose(35, roll), camera, 0, 1);
            assertTrue(Hold.good(best, camera, false));
            if (camera && roll != 0) assertEquals(Math.signum(roll), Math.signum(best[3]), 0);
        }
    }

    @Test public void greenIsNotLostToATremor() {
        assertFalse(Hold.good(pose(23, 45), true, false));
        assertTrue(Hold.good(pose(23, 45), true, true));
    }

    @Test public void saysWhenTooFast() {
        Coach c = new Coach();
        String said = "";
        for (int ms = 0; ms <= 4000; ms += 200) said = c.say(ms, pose(0, 45), ms * 0.0003);
        assertEquals("", said);
        for (int ms = 4200; ms <= 8000; ms += 200) said = c.say(ms, pose(0, 45), 1.2 + (ms - 4000) * 0.0012);
        assertEquals(Coach.PACE, said);
        c = new Coach();
        for (int ms = 0; ms <= 1200; ms += 200) {
            double a = Math.toRadians(ms * 0.15); // 150 degrees a second
            said = c.say(ms, new float[]{(float) Math.cos(a), (float) Math.sin(a), 0, 0, 0, -1}, 0);
        }
        assertEquals(Coach.TURN, said);
    }

    @Test public void namesAreKeptMovedAndTakenAway() {
        Mapper m = new Mapper();
        m.line(Mapper.name(1, 2, 0, "Frid\tge"));
        m.line(Mapper.name(5, 2, 0, "Bed"));
        m.line(Mapper.name(1.2, 2, 0, "Freezer")); // the same spot
        Mapper.Picture p = m.picture(true);
        assertEquals(2, p.names.size());
        assertEquals("Freezer", p.names.get(1).text);
        m.line(Mapper.name(5, 2, 0, ""));
        assertEquals(1, m.picture(true).names.size());
    }

    @Test public void aNameGoesWithItsMapWhenMerged() {
        Same way = Same.laid(10, 0, Math.PI / 2);
        assertEquals(Mapper.name(8, 1, 0, "Bed"), way.line(Mapper.name(1, 2, 0, "Bed")));
    }
}
