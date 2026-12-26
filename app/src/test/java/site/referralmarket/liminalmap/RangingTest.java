package site.referralmarket.liminalmap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Two pretend phones in a pretend room, each with its own clock, hearing both chirps. */
public class RangingTest {
    private static final double SOUND = 343;

    /** Adds a tone, sliding from one pitch to another, starting at a moment that need not fall on a sample. */
    private static void add(double[] into, double start, int length, double fromHz, double toHz, double loud) {
        double seconds = length / 48000.0;
        for (int i = Math.max(0, (int) Math.ceil(start)); i < Math.min(into.length, start + length); i++) {
            double t = (i - start) / 48000.0;
            into[i] += loud * Math.sin(Math.PI * t / seconds) * Math.cos(2 * Math.PI * (fromHz * t + (toHz - fromHz) * t * t / (2 * seconds)));
        }
    }

    private static double hum; // how loud the room is: talk and a TV, mostly low

    private static short[] record(double[] sound, Random r) {
        short[] out = new short[sound.length];
        double low = 0, lower = 0, k = 0.12; // room noise: talk, steps, a TV
        for (int i = 0; i < out.length; i++) {
            low += k * (r.nextGaussian() - low);
            lower += k * (low - lower);
            out[i] = (short) Math.max(-32000, Math.min(32000, sound[i] + r.nextGaussian() * 6 + hum * lower / Math.sqrt(k / 4)));
        }
        return out;
    }

    private static double straight = 1; // how much of the direct sound gets across; less when both speakers face a wall

    /** The middle distance both ends agree on, for two phones this far apart. fast: how much quicker the other clock runs. */
    private List<Double> measure(Chirp chirp, double metres, double fast, long seed, boolean together) {
        Random r = new Random(seed);
        int seconds = 9;
        double[] mine = new double[48000 * seconds], theirs = new double[48000 * seconds];
        Ranging.Tone answer = Ranging.answer(chirp);
        double own = 12000, loud = own * 0.03 / Math.max(0.3, metres); // much quieter across the room than in the hand
        double myStart = 500 + r.nextInt(4000), theirStart = together ? myStart + 100 : 500 + r.nextInt(40000);
        double fly = metres / SOUND * 48000, self = 0.05 / SOUND * 48000;
        double wall = (metres + 1.7) / SOUND * 48000; // a bounce that takes the long way round
        for (double t = myStart; t < mine.length; t += Chirp.PERIOD) { // my chirp, heard by both
            add(mine, t + self, Chirp.LENGTH, chirp.lowHz, chirp.highHz, own);
            add(mine, t + 2.0 / SOUND * 48000, Chirp.LENGTH, chirp.lowHz, chirp.highHz, own * 0.05);
            double there = (t + fly) * (1 + fast), echo = (t + wall) * (1 + fast);
            add(theirs, there, Chirp.LENGTH, chirp.lowHz, chirp.highHz, loud * straight);
            add(theirs, echo, Chirp.LENGTH, chirp.lowHz, chirp.highHz, loud * 0.8);
        }
        boolean wide = chirp.highHz - chirp.lowHz > 10000;
        double from = wide ? 22000 : chirp.highHz, to = wide ? 17500 : chirp.lowHz;
        for (double t = theirStart; t < theirs.length; t += Ranging.BEAT) { // theirs, on their clock
            add(theirs, t + self, Ranging.ANSWER, from, to, own);
            double sent = t / (1 + fast); // the same moment on my clock
            add(mine, sent + fly, Ranging.ANSWER, from, to, loud * straight);
            add(mine, sent + wall, Ranging.ANSWER, from, to, loud * 0.8);
        }
        final List<double[]> atMine = new ArrayList<>(), atTheirs = new ArrayList<>(); // when, samples
        final long[] now = {0};
        Sonar sonar = new Sonar(chirp, new Sonar.Listener() {
            @Override public void ping(long at, double direct, double quiet, double high, byte[] profile) { }
            @Override public void deaf() { }
            @Override public void other(long at, double after) { atMine.add(new double[]{at, after}); }
        });
        sonar.answer = answer;
        Ranging.Stay stay = new Ranging.Stay(chirp, new Ranging.Stay.Listener() {
            @Override public void heard(double before) { atTheirs.add(new double[]{now[0], before}); }
            @Override public void own(double loudness) { }
        });
        short[] a = record(mine, r), b = record(theirs, r);
        for (int i = 0; i + 960 <= a.length; i += 960) {
            now[0] = i;
            sonar.feed(a, i, 1, 960);
            stay.feed(b, i, 1, 960);
        }
        List<Double> out = new ArrayList<>();
        for (double[] m : atMine) {
            double[] near = null;
            for (double[] t : atTheirs) if (Math.abs(t[0] - m[0]) < 24000 && (near == null || Math.abs(t[0] - m[0]) < Math.abs(near[0] - m[0]))) near = t;
            if (near != null) out.add(Ranging.metres(m[1], near[1]));
        }
        return out;
    }

    private static double middle(List<Double> of) {
        List<Double> s = new ArrayList<>(of);
        Collections.sort(s);
        return s.get(s.size() / 2);
    }

    @Test public void measuresTheGapBetweenTwoPhones() {
        for (Chirp c : new Chirp[]{Chirp.audibleLow(), Chirp.silent(), Chirp.silentNarrow(), Chirp.wide()}) {
            for (double metres : new double[]{0.4, 1.5, 3.2, 6}) {
                List<Double> got = measure(c, metres, 40e-6, (long) (metres * 100) + c.lowHz, false);
                assertTrue(c.name + " at " + metres + ": only " + got.size(), got.size() >= 3);
                double mid = middle(got);
                System.out.println(c.name + " " + metres + " m -> " + String.format("%.2f", mid) + " from " + got.size());
                assertEquals(c.name + " " + metres, metres, mid, 0.08);
            }
        }
    }

    /** Side by side on a counter, both facing a wall: what comes off the wall is far louder than what goes straight across. */
    @Test public void aWallEchoLouderThanTheOtherPhoneIsNotTheOtherPhone() {
        straight = 0.2;
        try {
            for (Chirp c : new Chirp[]{Chirp.audibleLow(), Chirp.silent()}) {
                for (int seed = 0; seed < 4; seed++) {
                    List<Double> got = measure(c, 0.45, 40e-6, seed, false);
                    assertTrue(c.name + ": only " + got.size(), got.size() >= 3);
                    System.out.println("weak straight " + c.name + " -> " + String.format("%.2f", middle(got)) + " from " + got.size());
                    assertEquals(c.name, 0.45, middle(got), 0.1);
                }
            }
        } finally {
            straight = 1;
        }
    }

    @Test public void chirpsThatStartOnTopOfEachOtherComeApart() {
        List<Double> got = measure(Chirp.audibleLow(), 1.2, -60e-6, 7, true);
        assertTrue("only " + got.size(), got.size() >= 2);
        assertEquals(1.2, middle(got), 0.08);
    }

    @Test public void saysNothingWhenTheOtherPhoneIsSilent() {
        Random r = new Random(3);
        double[] mine = new double[48000 * 6];
        Chirp c = Chirp.silent();
        for (double t = 700; t < mine.length; t += Chirp.PERIOD) {
            add(mine, t, Chirp.LENGTH, c.lowHz, c.highHz, 12000);
            add(mine, t + 300, Chirp.LENGTH, c.lowHz, c.highHz, 900);
            add(mine, t + 1500, Chirp.LENGTH, c.lowHz, c.highHz, 200);
        }
        final int[] heard = {0};
        Sonar sonar = new Sonar(c, new Sonar.Listener() {
            @Override public void ping(long at, double direct, double quiet, double high, byte[] profile) { }
            @Override public void deaf() { }
            @Override public void other(long at, double after) { heard[0]++; }
        });
        sonar.answer = Ranging.answer(c);
        short[] a = record(mine, r);
        sonar.feed(a, 0, 1, a.length);
        assertEquals(0, heard[0]);
    }

    @Test public void findsWhereTheOtherPhoneIs() {
        Random r = new Random(5);
        List<double[]> from = new ArrayList<>();
        for (int i = 0; i < 40; i++) { // once round a room
            double a = i / 40.0 * 2 * Math.PI, x = 2.5 * Math.cos(a), y = 1.8 * Math.sin(a);
            double d = Math.hypot(x - 1.1, y - 0.6) + r.nextGaussian() * 0.08;
            if (i % 9 == 0) d += 1.5; // off a wall
            from.add(new double[]{x, y, d});
        }
        double[] at = Ranging.locate(from);
        assertNotNull(at);
        assertEquals(1.1, at[0], 0.2);
        assertEquals(0.6, at[1], 0.2);
    }

    @Test public void aStraightWalkCannotSayWhichSide() {
        List<double[]> from = new ArrayList<>();
        for (int i = 0; i < 30; i++) from.add(new double[]{i * 0.2, 0, Math.hypot(i * 0.2 - 3, 2)});
        assertNull(Ranging.locate(from));
    }

    @Test public void oneOddDistanceIsNotBelievedUntilAnotherAgrees() {
        Ranging.Meter m = new Ranging.Meter();
        double gap = 2 * 3 * 48000 / 343.0; // samples the two ears differ by at about 3 m
        assertTrue(Double.isNaN(m.mine(1000 + gap, 0)));
        assertTrue("nothing to agree with yet", Double.isNaN(m.theirs(1000, 10)));
        m.mine(1000 + gap, 1000);
        assertEquals(3, m.theirs(1000, 1010), 0.1);
        m.mine(1000 + 3 * gap, 2000);
        assertTrue("a jump to 9 m", Double.isNaN(m.theirs(1000, 2010)));
        m.mine(1000 + gap, 3000);
        assertEquals(3, m.theirs(1000, 3010), 0.1);
        m.mine(1000 + gap, 4000);
        assertTrue("too long apart to be the same moment", Double.isNaN(m.theirs(1000, 6000)));
    }

    /** One phone turned away: hardly anything goes straight across, and most of what arrives has bounced. */
    @Test public void aPhoneFacingAwayIsStillMeasuredStraightAcross() {
        straight = 0.1;
        try {
            for (Chirp c : new Chirp[]{Chirp.audibleLow(), Chirp.silent()}) {
                for (int seed = 0; seed < 4; seed++) {
                    List<Double> got = measure(c, 0.45, 40e-6, seed, false);
                    assertTrue(c.name + ": only " + got.size(), got.size() >= 3);
                    System.out.println("facing away " + c.name + " -> " + String.format("%.2f", middle(got)) + " from " + got.size());
                    assertEquals(c.name, 0.45, middle(got), 0.1);
                }
            }
        } finally {
            straight = 1;
        }
    }

    @Test public void oneReadingOffAWallDoesNotShow() {
        Ranging.Meter m = new Ranging.Meter();
        double gap = 2 * 0.45 * 48000 / 343.0;
        for (int beat = 0; beat < 4; beat++) { m.mine(1000 + gap, beat * 1000L); m.theirs(1000, beat * 1000L + 10); }
        m.mine(1000 + 3 * gap, 4000); // a bounce, near enough to the others to get past the first check
        assertEquals(0.5, m.theirs(1000, 4010), 0.01);
        m.mine(1000 + gap, 5000);
        assertEquals(0.5, m.theirs(1000, 5010), 0.01);
        for (int beat = 6; beat < 9; beat++) m.mine(1000 + 2 * gap, beat * 1000L); // really moved
        m.theirs(1000, 8010);
        m.mine(1000 + 2 * gap, 9000);
        m.theirs(1000, 9010);
        m.mine(1000 + 2 * gap, 10000);
        assertEquals(0.95, m.theirs(1000, 10010), 0.01);
    }

    @Test public void distancesReadToTheHalfFoot() {
        assertEquals("1.5 ft", Ranging.feet(0.46));
        assertEquals("2 ft", Ranging.feet(0.6));
        assertEquals("20 ft", Ranging.feet(6.1));
    }

    @Test public void theMapShowsWhereTheOtherPhoneWasLeft() {
        Walk w = new Walk(MapperTest.room(3), 1.0, 1.0);
        for (int lap = 0; lap < 2; lap++) MapperTest.lap(w, lap);
        Mapper m = new Mapper();
        int next = 0;
        for (String line : w.lines) {
            m.line(line);
            String[] p = line.split("\t");
            if (!p[0].equals("S")) continue;
            long ms = Long.parseLong(p[1]);
            while (next < w.truth.size() && w.truth.get(next)[2] <= ms) next++;
            if (next > 0) m.line(Mapper.apart(ms, Math.hypot(w.truth.get(next - 1)[0] - 2.5, w.truth.get(next - 1)[1] - 2.0)));
        }
        m.line(Mapper.stayed(w.lines.size(), 48.5, 33));
        Mapper.Picture out = m.picture(true);
        assertNotNull(out.stay);
        double[] at = MapperTest.home(MapperTest.lay(w, m), out.stay[0], out.stay[1]);
        System.out.println("other phone placed " + Math.hypot(at[0] - 2.5, at[1] - 2.0) + " m off");
        assertEquals(0, Math.hypot(at[0] - 2.5, at[1] - 2.0), 0.6);
        assertEquals(48.5f, out.stayMagnetic, 0.01f);
    }

    @Test public void wifiAloneStillFindsItRoughlyAndLeavesThePathAlone() {
        Random noise = new Random(11);
        Walk w = new Walk(MapperTest.room(3), 1.0, 1.0);
        for (int lap = 0; lap < 2; lap++) MapperTest.lap(w, lap);
        Mapper m = new Mapper();
        int next = 0;
        for (String line : w.lines) {
            m.line(line);
            String[] p = line.split("\t");
            if (!p[0].equals("S")) continue;
            long ms = Long.parseLong(p[1]);
            while (next < w.truth.size() && w.truth.get(next)[2] <= ms) next++;
            if (next > 0) m.line(Mapper.roughly(ms, Math.hypot(w.truth.get(next - 1)[0] - 2.5, w.truth.get(next - 1)[1] - 2.0) + noise.nextGaussian() * 0.8));
        }
        m.line(Mapper.stayed(w.lines.size(), 48.5, 33));
        Mapper.Picture out = m.picture(true);
        assertNotNull(out.stay);
        double[] at = MapperTest.home(MapperTest.lay(w, m), out.stay[0], out.stay[1]);
        System.out.println("other phone placed " + Math.hypot(at[0] - 2.5, at[1] - 2.0) + " m off");
        assertEquals(0, Math.hypot(at[0] - 2.5, at[1] - 2.0), 1.5);
        assertEquals(48.5f, out.stayMagnetic, 0.01f);
    }

    @Test public void talkAndATvDoNotDrownTheOtherPhone() {
        hum = 1500; // many times louder than the other phone's chirp, but far lower in pitch
        for (double metres : new double[]{1, 3}) {
            List<Double> d = measure(Chirp.silent(), metres, 0.00002, 1, false);
            assertTrue("only " + d.size(), d.size() >= 5);
            assertEquals(metres, middle(d), 0.3);
        }
        hum = 0;
    }
}
