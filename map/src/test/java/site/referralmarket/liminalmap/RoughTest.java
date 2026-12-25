package site.referralmarket.liminalmap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class RoughTest {
    @Test public void chirpsTeachWifiHowFarOffItIs() {
        Rough r = new Rough();
        for (int i = 0; i < 6; i++) {
            r.chirp(2.0, i * 1000);
            r.wifi(3.1, i * 1000 + 200); // reads 1.1 too far
        }
        assertEquals(1.1, r.bias(), 0.01);
        assertEquals(8.0, r.wifi(9.1, 60000), 0.01); // long after the last chirp
    }

    @Test public void oneStrayReadingDoesNotMoveIt() {
        Rough r = new Rough();
        for (int i = 0; i < 5; i++) r.wifi(4.0 + (i == 2 ? 6 : 0), i * 1000);
        assertEquals(4.0, r.now(5000), 0.01);
        assertTrue(Double.isNaN(r.now(60000))); // old news
    }

    @Test public void staysAtNothingWithoutChirpsAndNeverGoesNegative() {
        Rough r = new Rough();
        assertEquals(0, r.bias(), 0);
        assertEquals(0, r.wifi(-0.4, 0), 0);
    }
}
