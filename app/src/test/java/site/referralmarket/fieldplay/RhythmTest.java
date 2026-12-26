package site.referralmarket.fieldplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Random;

import org.junit.Test;

public class RhythmTest {
    /** Ten readings a second, a little unevenly, as the phone takes them. */
    private static List<Rhythm.Found> run(int seconds, double effect, double noise, double drift, long lag, long seed) {
        Random r = new Random(seed);
        Rhythm rhythm = new Rhythm();
        for (long t = 0; t < seconds * 1000L; t += 95 + r.nextInt(12)) {
            boolean on = (t - lag + 1000) % 1000 < 500;
            float v = (float) (48 + (on ? effect : 0) + noise * r.nextGaussian() + drift * t / 1000.0);
            rhythm.add("Magnetic field", "µT", 3, "Vibration motor", 1000, t, v);
        }
        return rhythm.found();
    }

    @Test public void aSmallBeatAddsUpOverMinutes() {
        // a quarter of the noise on each reading: invisible on any one pulse
        List<Rhythm.Found> found = run(300, 0.5, 2, 0, 130, 1);
        assertEquals(1, found.size());
        assertEquals(0.5, found.get(0).size, 0.2);
        assertTrue(found.get(0).line(), found.get(0).line().startsWith("In time with Vibration motor: Magnetic field by about 0."));
    }

    @Test public void noiseAndDriftAreNotABeat() {
        int fooled = 0;
        for (int seed = 0; seed < 100; seed++) fooled += run(120, 0, 2, 0.05, 0, seed).size();
        assertTrue("fooled " + fooled + " times in 100", fooled <= 2);
    }

    @Test public void tooShortSaysNothing() {
        assertEquals(0, run(40, 3, 0.5, 0, 0, 2).size());
    }

    @Test public void aSteadyReadingFollowsNothing() {
        assertEquals(0, run(300, 0, 0, 0, 0, 3).size());
    }
}
