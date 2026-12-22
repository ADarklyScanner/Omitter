package site.referralmarket.fieldplay;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class RecordsTest {
    @Test public void eventsSurviveBeingSaved() {
        Timeline.Event e = Timeline.Event.parse(new Timeline.Event(5, Timeline.CHANGE, 7, "a\nb\tc").line());
        assertEquals(5, e.at);
        assertEquals(7, e.moment);
        assertEquals("a\nb c", e.text);
        assertEquals(null, Timeline.Event.parse("half a li"));
    }

    @Test public void changesInOneMomentAreGrouped() {
        List<Timeline.Event> g = Timeline.grouped(Arrays.asList(
                new Timeline.Event(1, Timeline.CHANGE, 9, "light"),
                new Timeline.Event(2, Timeline.DEVICE, 0, "phone"),
                new Timeline.Event(3, Timeline.CHANGE, 9, "sound"),
                new Timeline.Event(8, Timeline.CHANGE, 0, "x"),
                new Timeline.Event(9, Timeline.CHANGE, 0, "y")));
        assertEquals(4, g.size());
        assertEquals("light\n+ sound", g.get(0).text);
    }

    @Test public void readingsComeBackWithGaps() {
        Recorder.Moment m = Recorder.parse(3, "changed\tLight\nseconds\tLight (lux)\tSound\n-0.1\t5.000\t\n0.0\t9.500\t2.000\n");
        assertEquals("Light", m.changed.get(0));
        assertEquals(2, m.seconds.length);
        assertEquals(9.5f, m.values[0][1], 0);
        assertTrue(Float.isNaN(m.values[1][0]));
    }

    @Test public void theLoudestPitchIsFound() {
        for (int hz : new int[]{440, 2500, 17500}) {
            short[] tone = new short[Fft.SIZE];
            for (int i = 0; i < tone.length; i++) tone[i] = (short) (3000 * Math.sin(2 * Math.PI * hz * i / Fft.RATE));
            assertEquals(hz, Fft.loudest(Fft.loudness(tone, 0)), 22);
        }
        assertEquals(0, Fft.loudest(Fft.loudness(new short[Fft.SIZE], 0)), 0);
    }
}
