package site.referralmarket.fieldplay;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import org.junit.Test;

public class AloneTest {
    @Test public void oneOutputOverManyRuns() {
        assertTrue(Rules.alone(18, 1, 20));
        assertTrue(Rules.alone(8, 0, 20)); // only sometimes, but never without
        assertFalse(Rules.alone(6, 3, 20));
        assertFalse(Rules.alone(0, 0, 0));
    }

    @Test public void stopsOnceItIsPlain() {
        assertFalse(Rules.settled(3, 0, 5, 20));
        assertTrue(Rules.settled(10, 0, 10, 20));
        assertTrue(Rules.settled(1, 1, 10, 20));
        assertFalse(Rules.settled(3, 0, 10, 20)); // could still turn out either way
        assertTrue(Rules.settled(3, 0, 20, 20));
    }

    @Test public void theSummaryCountsWhatKeptTimeAndWhatWasTriedAlone() {
        String report = "Result\n\nLooking for: Magnetic field\n\nFirst pass: 5/6 with it, 0/6 without\n  Speaker + Flashlight (on 500 ms)\n"
                + "\nSecond pass: 5/6 with it, 0/6 without\n  Speaker + Flashlight (on 500 ms)\n"
                + "\nFlashlight alone: 18/20 with it, 1/20 without\n  Flashlight (on 500 ms)\n";
        Digest d = Digest.of(Arrays.asList(
                "1000\tRESULT\t0\t" + report.replace("\n", "\\n"),
                "2000\tINFO\t0\tIn time with Vibration motor: Radio burst by about 1.20 dB (240 cycles of 1.0 s)"),
                Arrays.asList(), Arrays.asList());
        String card = d.card();
        assertTrue(card, card.contains("18 of 20 with it"));
        assertTrue(card, card.contains("Radio burst: in time with the outputs"));
        assertTrue(card, card.contains("Kept time with Vibration motor: about 1.20 dB, over 240 cycles"));
    }
}
