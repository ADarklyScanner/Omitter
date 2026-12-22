package site.referralmarket.fieldplay;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RulesTest {
    private static final int BUZZ = 1 << Config.VIBRATE, SOUND = 1 << Config.SPEAKER,
            TORCH = 1 << Config.TORCH, NFC = 1 << Config.NFC;

    @Test public void phoneSensingItself() {
        assertTrue(Rules.self("lsm6 Gravity", BUZZ));
        assertTrue(Rules.self("Game Rotation Vector", BUZZ));
        assertTrue(Rules.self("Magnetic field", SOUND));
        assertTrue(Rules.self("Camera view", TORCH));
        assertFalse(Rules.self("Magnetic field", NFC));
        assertFalse(Rules.self("Light", BUZZ));
        assertFalse(Rules.self("Radio burst", SOUND | BUZZ | TORCH));
    }

    @Test public void passingNeedsAClearGap() {
        assertTrue(Rules.convincing(4, 1));
        assertFalse(Rules.convincing(3, 0));
        assertFalse(Rules.convincing(5, 3));
    }

    @Test public void traitsNeverCoverPhonesOrTrackers() {
        byte[] data = {1, 2, 3, 4, 5};
        assertEquals("", Rules.trait(76, data, ""));
        assertEquals("", Rules.trait(999, data, "0000feed-0000-1000-8000-00805f9b34fb"));
        assertEquals("", Rules.trait(999, new byte[]{1}, ""));
        assertEquals(Rules.trait(999, data, "x"), Rules.trait(999, data.clone(), "x"));
        assertFalse(Rules.trait(999, data, "").isEmpty());
    }

    @Test public void resultsSayOnlyWhatWasCounted() {
        assertTrue(Rules.result(5, 1, 6, 0, 6).startsWith("LINKED"));
        assertTrue(Rules.result(5, 1, 3, 2, 6).startsWith("UNCLEAR"));
        assertTrue(Rules.result(3, 1, -1, -1, 6).startsWith("UNCLEAR"));
        assertTrue(Rules.result(3, 3, -1, -1, 6).startsWith("NOT LINKED"));
        assertTrue(Rules.result(0, 0, -1, -1, 6).startsWith("SEEN ONCE"));
    }

    @Test public void strongerIsNotCalledCloser() {
        assertFalse(Rules.plain("Strongest Bluetooth", -80, -50).contains("closer"));
    }
}
