package site.referralmarket.fieldplay;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class DigestTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private static final long T = 1_798_000_000_000L;

    private static String line(long after, String kind, String text) {
        return new Timeline.Event(T + after, kind, 0, text).line();
    }

    private static String change(long after, String reading, String from, String to, String mark) {
        return line(after, Timeline.CHANGE, "It changed\n" + reading + " " + from + " to " + to + " µT" + mark);
    }

    private static String test(long after, String reading, String verdict, int with, int without) {
        return line(after, Timeline.RESULT, reading + ": " + verdict + "\n\nLooking for: " + reading + "\n\nFirst pass: "
                + with + "/6 with it, " + without + "/6 without\n  Speaker + Flashlight (on 500 ms, off 500 ms)\n");
    }

    private static List<String> none() { return new ArrayList<>(); }

    @Test public void repeatedTestsOfOneReadingAreCountedTogether() {
        Digest d = Digest.of(Arrays.asList(
                test(1000, "Rotation", "Unclear: 3 of 6 with it, 0 of 6 without", 3, 0),
                test(2000, "Rotation", "No link found: 0 of 6 with it, 2 of 6 without", 0, 2),
                test(3000, "Rotation", "No link found: 1 of 6 with it, 2 of 6 without", 1, 2)), none(), none());
        assertEquals(1, d.findings.size());
        assertEquals(Digest.NO_LINK, d.findings.get(0).label);
        assertTrue(d.findings.get(0).detail, d.findings.get(0).detail.contains("Tested 3 times with Speaker + Flashlight: 4 of 18 with it, 4 of 18 without"));
        assertTrue(d.top().isEmpty());
    }

    @Test public void aLinkRisesAboveLuckAndThePhoneItselfSinks() {
        List<String> session = new ArrayList<>(Arrays.asList(
                line(0, Timeline.INFO, "Started watching. A phone"),
                change(1000, "Light", "20", "90", ""),
                change(5000, "Light", "20", "95", ""),
                change(9000, "Sound level", "30", "60", " " + Digest.OWN),
                change(12000, "Movement", "9.8", "12", " " + Digest.MOVED),
                change(15000, "Magnetic field", "40", "52", ""),
                test(20000, "Magnetic field", "Linked: 6 of 6 with it, 0 of 6 without; then 5 and 0", 6, 0),
                test(30000, "Air pressure", "Seen once: did not happen again in 12 tries", 0, 0)));
        Digest d = Digest.of(session, none(), none());
        assertEquals("Magnetic field", d.top().get(0).reading);
        assertEquals(Digest.LINKED, d.top().get(0).label);
        assertEquals("Light", d.top().get(1).reading);
        assertEquals(2, d.top().size());
        assertEquals(1, d.own);
        assertEquals(1, d.moved);
        assertTrue(d.card(), d.card().contains("Tested, no link found: Air pressure"));
    }

    @Test public void radioAndBatteryDoNotCrowdTheTop() {
        List<String> session = new ArrayList<>();
        for (int i = 0; i < 30; i++) session.add(change(i * 3000, "Battery current", "200", "900", ""));
        session.add(change(100_000, "Proximity", "5", "0", ""));
        session.add(change(105_000, "Proximity", "5", "0", ""));
        Digest d = Digest.of(session, none(), none());
        assertEquals("Proximity", d.top().get(0).reading);
        assertEquals(1, d.top().size());
    }

    @Test public void chanceMatchesFishersTable() {
        assertEquals(20.0 / 220, Digest.chance(3, 6, 0, 6), 1e-9);
        assertEquals(1.0 / 924, Digest.chance(6, 6, 0, 6), 1e-9);
        assertEquals(1, Digest.chance(0, 6, 0, 6), 1e-9);
    }

    @Test public void manySightingsAreCountedNotListed() {
        Digest d = Digest.of(Arrays.asList(
                line(0, Timeline.DEVICE, "New in the last minute: 37 Bluetooth and 12 Wi-Fi"),
                line(60000, Timeline.DEVICE, "New in the last minute: 3 Bluetooth and 0 Wi-Fi")), none(), none());
        assertEquals(40, d.bluetooth);
        assertEquals(12, d.wifi);
        Digest listed = Digest.of(Arrays.asList(line(0, Timeline.INFO, "x")), none(), Arrays.asList(
                "Heard Bluetooth: Unnamed aa:bb:cc:dd:ee:01 (-90 dBm)\t1\t2\t5",
                "Heard Wi-Fi: Kitchen aa:bb:cc:dd:ee:02 (-40 dBm)\t1\t2\t5"));
        assertEquals(1, listed.bluetooth);
        assertEquals(1, listed.wifi);
        assertEquals(1, listed.named);
    }

    @Test public void twoPhonesSeeingTheSameThingIsSetAgainstLuck() {
        List<String> one = new ArrayList<>(), two = new ArrayList<>(), apart = new ArrayList<>();
        for (List<String> phone : Arrays.asList(one, two, apart)) phone.add(line(0, Timeline.INFO, "start"));
        for (int i = 1; i <= 4; i++) {
            one.add(change(i * 100_000, "Magnetic field", "40", "50", ""));
            two.add(change(i * 100_000 + 700, "Magnetic field", "41", "52", ""));
            apart.add(change(i * 100_000 + 30_000, "Magnetic field", "41", "52", ""));
        }
        for (List<String> phone : Arrays.asList(one, two, apart)) phone.add(line(600_000, Timeline.INFO, "Stopped"));
        String together = Digest.of(one, none(), none()).compare(Digest.of(two, none(), none()).export());
        assertTrue(together, together.contains("Magnetic field: 4 together") && together.contains("More than luck"));
        String not = Digest.of(one, none(), none()).compare(Digest.of(apart, none(), none()).export());
        assertTrue(not, not.contains("No change happened on both phones"));
        assertEquals(null, Digest.of(one, none(), none()).compare("a shopping list"));
    }

    @Test public void aMinuteIsItsMiddleReading() {
        Tally tally = new Tally();
        assertEquals(null, tally.add(0, new float[]{1, Float.NaN}, Tally.STILL));
        assertEquals(null, tally.add(1000, new float[]{9, Float.NaN}, Tally.STILL));
        assertEquals(null, tally.add(2000, new float[]{2, Float.NaN}, Tally.MOVED));
        assertEquals("0\tstill\t2.000\t", tally.add(60_000, new float[]{7, 3}, Tally.MOVED));
        assertEquals("60000\tmoved\t7.000\t3.000", tally.end());
        assertEquals(null, tally.end());
        Digest.Minutes read = Digest.Minutes.read(Arrays.asList(Tally.header(Arrays.asList("Light (lux)", "Proximity (cm)")),
                "0\tstill\t2.000\t", "60000\tmoved\t7.000\t3.000"));
        assertEquals(0, read.column("Light"));
        assertTrue(Float.isNaN(read.values.get(0)[1]));
    }

    @Test public void anOldRecordingLeavesItsSummaryBehind() throws Exception {
        File root = temp.newFolder();
        for (int i = 1; i <= 3; i++) {
            Shelf.append(new File(root, "sessions/" + i + ".tsv"), change(0, "Light", "1", "50", ""));
            Shelf.append(Shelf.minutes(root, i + ".tsv"), "time\tactivity\tLight (lux)");
        }
        Shelf.trim(root, 2);
        assertFalse(new File(root, "sessions/1.tsv").exists());
        assertFalse(Shelf.minutes(root, "1.tsv").exists());
        assertTrue(new File(root, "summaries/1.txt").exists());
        assertTrue(new File(root, "sessions/2.tsv").exists());
        assertTrue(Shelf.minutes(root, "3.tsv").exists());
    }
}
