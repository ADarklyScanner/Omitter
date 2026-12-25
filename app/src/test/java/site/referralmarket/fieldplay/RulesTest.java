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

    /** Names as a Galaxy S25 Ultra gives them. */
    @Test public void sensorsOnARealPhone() {
        assertEquals("lsm6dsv_0 Gyroscope (raw, uncorrected)", Rules.sensor("lsm6dsv_0 Gyroscope-Uncalibrated Non-wakeup"));
        assertEquals("Tilt Detector", Rules.sensor("Tilt Detector  Wakeup"));
        assertEquals("Hall IC", Rules.sensor("Hall IC"));
        assertTrue(Rules.self("STK6D2X Rear ALS", TORCH)); // it sits right beside the flash
        assertTrue(Rules.self("Back_Tap", BUZZ));
        assertFalse(Rules.self("Hall IC", TORCH));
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
        assertTrue(Rules.result(5, 1, 6, 0, 6).startsWith("Linked"));
        assertTrue(Rules.result(5, 1, 3, 2, 6).startsWith("Unclear"));
        assertTrue(Rules.result(3, 1, -1, -1, 6).startsWith("Unclear"));
        assertTrue(Rules.result(3, 3, -1, -1, 6).startsWith("No link found"));
        assertTrue(Rules.result(0, 0, -1, -1, 6).startsWith("Seen once"));
    }

    /** Alerts in an hour of steady random noise, 50 readings a second. */
    private static int alerts(float floor, double noise, float sensitivity) {
        java.util.Random random = new java.util.Random(7);
        Watcher.Signal s = new Watcher.Signal("test", "", floor);
        int n = 0;
        for (int i = 0; i < 180000; i++) {
            float x = (float) (45 + noise * random.nextGaussian());
            if (s.step(x, 1000 + i * 20L, Rules.threshold(floor, s.spread, sensitivity), false)) n++;
        }
        return n;
    }

    @Test public void steadyNoiseIsNotNews() {
        for (float sensitivity : new float[]{0.5f, 1, 2, 5}) {
            for (double noise : new double[]{0.3, 0.6, 1.5}) {
                int n = alerts(3, noise, sensitivity);
                assertTrue(n + " alerts at sensitivity " + sensitivity + ", noise " + noise, n <= 10);
            }
        }
    }

    @Test public void higherSensitivityNoticesSmallerJumps() {
        for (float sensitivity : new float[]{1, 2}) {
            Watcher.Signal s = new Watcher.Signal("test", "", 3);
            boolean noticed = false;
            for (int i = 0; i < 1000; i++) {
                noticed |= s.step(i < 500 ? 45 : 47, 1000 + i * 20L, Rules.threshold(3, s.spread, sensitivity), false);
            }
            assertEquals(sensitivity == 2, noticed);
        }
    }

    @Test public void numbersStayShort() {
        assertEquals("900", Rules.number(900));
        assertEquals("48.8", Rules.number(48.76f));
        assertEquals("0.15", Rules.number(0.151f));
        assertEquals("-53", Rules.number(-53));
        assertEquals("0", Rules.number(0));
    }

    @Test public void sharedLogsNameNobody() {
        String log = "2026-12-22 19:00:01  Heard Wi-Fi: Sam's: house (5 dBm) aa:bb:cc:dd:ee:01 (-60 dBm) first time\n"
                + "2026-12-22 19:00:02  Heard Bluetooth: Unnamed 11:22:33:44:55:66 (-80 dBm), seen on 2 days\n"
                + "2026-12-22 19:00:03  A sound | Sound level 2 to 30 dB | running: nothing\n"
                + "19:00:04  Heard Wi-Fi: Sam's: house (5 dBm) AA:BB:CC:DD:EE:01 (-61 dBm) again\n"
                + "something else about 11:22:33:44:55:66";
        assertEquals("2026-12-22 19:00:01  Heard Wi-Fi: Wi-Fi 1 (-60 dBm) first time\n"
                + "2026-12-22 19:00:02  Heard Bluetooth: Bluetooth 2 (-80 dBm), seen on 2 days\n"
                + "2026-12-22 19:00:03  A sound | Sound level 2 to 30 dB | running: nothing\n"
                + "19:00:04  Heard Wi-Fi: Wi-Fi 1 (-61 dBm) again\n"
                + "something else about device 2", Rules.nameless(log));
    }

    @Test public void strongerIsNotCalledCloser() {
        assertFalse(Rules.plain("Strongest Bluetooth", -80, -50).contains("closer"));
    }

    @Test public void movementThatDipsBelowRestIsStillMovement() {
        assertEquals("Movement or vibration", Rules.plain("Movement", 9.83f, 8.17f));
        assertEquals("Movement or vibration", Rules.plain("Movement", 9.8f, 15.1f));
        assertEquals("Movement stopped", Rules.plain("Movement", 15.1f, 9.8f));
        assertEquals("Movement stopped", Rules.plain("Movement", 8.2f, 9.83f));
    }

    @Test public void twoNumbersThatRoundAlikeShowMore() {
        assertEquals("855.12 to 855.31", Rules.change(855.12f, 855.31f));
        assertEquals("38.4 to 49.4", Rules.change(38.4f, 49.4f));
    }
}
