package site.referralmarket.liminalmap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** What steps do while the camera has lost its place. */
public class GapTest {
    @Test public void stepsKeepTheDirectionTheCameraSaw() {
        Mapper m = new Mapper();
        double off = Math.toRadians(35); // the phone points off to one side of the way being walked
        long ms = 1000;
        for (int i = 0; i < 100; i++, ms += 100) {
            m.line(Mapper.camera(ms, (float) (i * 0.1), 0, 0)); // walking straight along x, a metre a second
            if (i % 6 == 5) m.line(Mapper.step(ms, off, 0.6));
        }
        Mapper.Picture before = m.picture(true);
        ms += 2000; // lost
        for (int i = 0; i < 20; i++, ms += 600) m.line(Mapper.step(ms, off, 0.6));
        Mapper.Picture after = m.picture(true);
        int a = before.path.length - 3, b = after.path.length - 3;
        assertEquals(12, after.path[b] - before.path[a], 1.0); // straight on
        assertEquals(0, after.path[b + 1] - before.path[a + 1], 1.5); // and not off to the side, which would be 7 m
    }

    @Test public void aFootfallIsNotAWallTap() {
        Mapper m = new Mapper();
        byte[] nothing = new byte[Sonar.BINS];
        for (int i = 0; i < 200; i++) {
            long ms = 1000 + i * 120;
            m.line(Mapper.camera(ms, i * 0.01f, 0, 0));
            m.line(Mapper.ping(ms, new float[]{0, 1, 0}, i == 100 ? 52 : 27, 3, nothing));
            m.line("A\t" + ms + "\t0 0 0 0,0 " + (i == 100 ? 200 : 5) + " 0 40,0 0 0 80,");
            if (i == 100) m.line(Mapper.step(ms + 100, 0, 0.6));
        }
        assertEquals(0, m.picture(false).taps.length);
    }

    @Test public void aShorterStrideShortensAStepOnlyOnce() {
        Laps laps = new Laps();
        laps.step(0, 0.6, null, false);
        laps.guessed(1.0);
        laps.stride(0.6);
        assertEquals(0.6, laps.place(1)[0], 0.001);
        laps.stride(0.8);
        assertEquals(0.8, laps.place(1)[0], 0.001);
    }

    @Test public void goingBackToTheStartIsNotAWalk() {
        Mapper m = new Mapper();
        long ms = 1000;
        for (int i = 0; i < 100; i++, ms += 100) m.line(Mapper.camera(ms, (float) (i * 0.1), 0, 0)); // ten metres
        double one = m.picture(true).metres;
        m.line("W");
        ms = 1000;
        for (int i = 0; i < 30; i++, ms += 100) m.line(Mapper.camera(ms, (float) (i * 0.1), 0, 0));
        Mapper.Picture p = m.picture(true);
        int leapt = 0;
        for (boolean l : p.leapt) if (l) leapt++;
        assertEquals(1, leapt);
        assertEquals(one + 3, p.metres, 1.0); // not another ten for the way back nobody walked
    }

    @Test public void aPhoneOnATableIsNotInAHand() {
        Mapper m = new Mapper();
        StringBuilder table = new StringBuilder(), hand = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            table.append(i % 2).append(" 0 1 ").append(i * 40).append(',');
            hand.append(i % 7 * 9).append(' ').append(i % 5 * 11).append(" 3 ").append(i * 40).append(',');
        }
        m.line("A\t1000\t" + table);
        assertTrue(m.resting(3000));
        m.line("A\t6000\t" + hand);
        assertFalse(m.resting(8000));
    }

    @Test public void stepsTakenInTheDarkAreKept() {
        float[] last = {2, 1, 0};
        // back turned: where it says it is means nothing, so the steps decide
        float[] on = Breaks.resume(true, last, new float[]{9, 9, 0}, 0.9, 0);
        assertEquals(2.9, on[0], 1e-6);
        assertEquals(1, on[1], 1e-6);
        // back still standing where it froze, though three steps went by
        on = Breaks.resume(false, last, new float[]{2.1f, 1, 0}, 0, 1.8);
        assertEquals(2.8, on[1], 1e-6);
        // back knowing where it is
        on = Breaks.resume(false, last, new float[]{3.5f, 1, 0}, 1.2, 0);
        assertEquals(3.5, on[0], 1e-6);
    }
}
