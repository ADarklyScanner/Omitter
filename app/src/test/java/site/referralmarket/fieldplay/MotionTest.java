package site.referralmarket.fieldplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class MotionTest {
    /** One fix a second at a speed, for so many seconds. Gives back the time after. */
    private static long drive(Motion m, long t, float speed, int seconds) {
        for (int i = 0; i < seconds; i++) m.speed(t += 1000, speed, 8);
        return t;
    }

    /** Steps about twice a second. */
    private static long walk(Motion m, long t, int steps) {
        for (int i = 0; i < steps; i++) {
            m.pull(t += 260, 9.0f, false);
            m.pull(t += 260, 12.0f, false);
        }
        return t;
    }

    @Test public void aCarIsRidingAndStopsInItAreNotGoing() {
        Motion m = new Motion();
        assertEquals(Motion.STILL, m.kind(1000));
        long t = drive(m, 1000, 15, 10);
        assertTrue(m.going(t));
        assertTrue(m.busy(t));
        t = drive(m, t, 0, 20); // a red light
        assertFalse(m.going(t));
        assertFalse(m.busy(t)); // still enough to test
        assertEquals(Motion.RIDING, m.kind(t)); // but what is normal here is a car's normal
        t = drive(m, t, 0, 200); // parked a while
        assertEquals(Motion.STILL, m.kind(t));
    }

    @Test public void onePoorFixIndoorsIsNotARide() {
        Motion m = new Motion();
        m.speed(1000, 12, 120);
        m.speed(2000, 12, 120);
        m.speed(3000, 12, 120);
        m.speed(4000, 4, 10); // a single jump
        m.speed(5000, 0, 10);
        assertFalse(m.going(5000));
    }

    @Test public void stepsAreWalkingAndRunningIsNotRiding() {
        Motion m = new Motion();
        long t = walk(m, 1000, 12);
        assertTrue(m.walking(t));
        assertEquals(Motion.WALKING, m.kind(t));
        for (int i = 0; i < 6; i++) {
            t = walk(m, t, 2);
            m.speed(t, 3.5f, 5); // a jog
        }
        assertFalse(m.going(t));
        assertFalse(m.walking(t + 5000));
    }

    @Test public void theMotorBuzzingIsNotSteps() {
        Motion m = new Motion();
        long t = 1000;
        for (int i = 0; i < 20; i++) {
            m.pull(t += 260, 9.0f, true);
            m.pull(t += 260, 12.0f, true);
        }
        assertFalse(m.walking(t));
    }

    @Test public void gettingOutAndWalkingEndsTheRide() {
        Motion m = new Motion();
        long t = drive(m, 1000, 12, 10);
        t = drive(m, t, 0, 20);
        t = walk(m, t, 10);
        assertEquals(Motion.WALKING, m.kind(t));
        assertEquals(Motion.STILL, m.kind(t + 10_000));
    }

    @Test public void aPocketIsCoveredAndCarried() {
        Motion m = new Motion();
        m.cover(1000, true); // face down on a table
        assertTrue(m.covered());
        assertFalse(m.pocketed(2000));
        m.turned(3000);
        assertTrue(m.pocketed(4000));
        m.cover(5000, false);
        assertFalse(m.covered());
        assertTrue(m.pocketed(7000)); // a squeeze as it comes out still counts
        assertFalse(m.pocketed(15_000));
    }
}
