package site.referralmarket.liminalmap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.Test;

public class TuningTest {
    /** The chirp straight from the speaker, an echo off a wall that far away, room noise and perhaps a whine. */
    private static short[] room(Chirp c, double wall, double whineHz) {
        short[] out = new short[Chirp.PERIOD * 9];
        Random random = new Random(7);
        int late = (int) (wall * 2 / 343 * Chirp.RATE);
        for (int i = 0; i < out.length; i++) {
            double v = random.nextGaussian() * 6 + (whineHz > 0 ? 1500 * Math.sin(2 * Math.PI * whineHz * i / Chirp.RATE) : 0);
            int at = i % Chirp.PERIOD;
            if (at < Chirp.LENGTH) v += 9000 * c.cos[at];
            if (wall > 0 && at >= late && at - late < Chirp.LENGTH) v += 250 * c.cos[at - late];
            out[i] = (short) Math.round(v);
        }
        return out;
    }

    private static Tuning.Heard judge(Chirp c, double wall, double whineHz) {
        short[] r = room(c, wall, whineHz);
        return Tuning.judge(c, r, 0, 1, r.length);
    }

    private static List<Chirp> all() {
        List<Chirp> all = new ArrayList<>(Tuning.silent());
        all.addAll(Tuning.audible());
        return all;
    }

    @Test public void everyChirpHearsAWallAndNoWallIsNotMistakenForOne() {
        for (Chirp c : all()) {
            Tuning.Heard with = judge(c, 0.92, 0), without = judge(c, 0, 0);
            assertTrue(c.name + " pings " + with.pings, with.pings >= 3);
            assertTrue(c.name + " wall " + with.wall, with.wall > Tuning.WALL);
            assertTrue(c.name + " empty " + without.wall, without.wall < Tuning.WALL);
        }
    }

    @Test public void aWhineInItsRangeCountsAgainstAChirp() {
        double quiet = judge(Chirp.silent(), 0.92, 0).clear, whining = judge(Chirp.silent(), 0.92, 19500).clear;
        assertTrue(quiet + " then " + whining, whining < quiet - 6);
        assertTrue(judge(Chirp.audible(), 0.92, 19500).clear > whining);
    }

    @Test public void eachCanBeFoundByName() {
        for (Chirp c : all()) {
            assertNotNull(Tuning.named(c.name));
            assertEquals(c.lowHz, Tuning.named(c.name).lowHz);
        }
    }
}
