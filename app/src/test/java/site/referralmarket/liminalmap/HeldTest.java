package site.referralmarket.liminalmap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Random;

import org.junit.Test;

public class HeldTest {
    /** Loudness after one chirp: hiss that differs every time, and a faint wall that doesn't. */
    private static byte[] ping(Random r, double wall, double strength) {
        byte[] profile = new byte[Sonar.BINS];
        for (int i = 0; i < profile.length; i++) {
            double a = 0.002 * r.nextGaussian(), b = 0.002 * r.nextGaussian();
            if (wall > 0) a += strength * Math.exp(-Math.pow((i - Sonar.bin(wall)) / 2.0, 2));
            profile[i] = Sonar.pack(Math.hypot(a, b));
        }
        return profile;
    }

    @Test public void aFaintFarWallComesUpOnceEnoughPingsPileUp() {
        Echoes echoes = new Echoes();
        Random r = new Random(3);
        double[] found = {};
        for (int i = 0; i < 48 && found.length == 0; i++) found = echoes.held(ping(r, 3.4, 0.006));
        assertTrue("nothing found", found.length >= 2);
        assertEquals(3.4, found[0], 0.1);
    }

    @Test public void hissAloneMakesNoWalls() {
        Echoes echoes = new Echoes();
        Random r = new Random(4);
        int made = 0;
        for (int i = 0; i < 600; i++) made += echoes.held(ping(r, 0, 0)).length / 2;
        assertTrue("made " + made, made <= 2);
    }

    @Test public void theOtherMicrophoneOnlyCountsOnceItHasShownItHearsSome() {
        Echoes echoes = new Echoes();
        Random r = new Random(5);
        double[] two = {1.0, 1, 2.5, 1};
        assertEquals(1, echoes.confirmed(two, ping(r, 1.0, 0.05))[1], 0); // nothing is judged on the first pings
        for (int i = 0; i < 30; i++) echoes.confirmed(two, ping(r, 1.0, 0.05));
        int doubted = 0;
        for (int i = 0; i < 40; i++) {
            float[] trust = echoes.confirmed(two, ping(r, 1.0, 0.05));
            assertEquals(1, trust[0], 0);
            if (trust[1] == 0.5f) doubted++;
        }
        assertTrue("doubted " + doubted, doubted > 20);
    }
}
