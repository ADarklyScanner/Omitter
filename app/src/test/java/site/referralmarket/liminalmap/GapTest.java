package site.referralmarket.liminalmap;

import static org.junit.Assert.assertEquals;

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

    @Test public void aShorterStrideShortensAStepOnlyOnce() {
        Laps laps = new Laps();
        laps.step(0, 0.6, null, false);
        laps.guessed(1.0);
        laps.stride(0.6);
        assertEquals(0.6, laps.place(1)[0], 0.001);
        laps.stride(0.8);
        assertEquals(0.8, laps.place(1)[0], 0.001);
    }
}
