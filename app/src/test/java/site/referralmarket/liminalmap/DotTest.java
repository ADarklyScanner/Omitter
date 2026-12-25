package site.referralmarket.liminalmap;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** A change noticed while standing gets a dot where that was. */
public class DotTest {
    @Test public void aChangeIsPinnedWhereItWasNoticed() {
        Mapper m = new Mapper();
        for (int i = 1; i <= 5; i++) m.line(Mapper.step(i * 600, 0, 0.7));
        m.line(Mapper.change(10000, 42, "It got brighter\nLight 50 to 900 lux"));
        m.line(Mapper.change(10100, 42, "The magnetic field got stronger"));
        for (int i = 1; i <= 5; i++) m.line(Mapper.step(12000 + i * 600, 0, 0.7));
        m.line(Mapper.change(20000, 43, "It got darker"));
        Mapper.Picture p = m.picture(true);
        assertEquals(2, p.changes.size()); // the two that happened together share one
        assertEquals("It got brighter\nLight 50 to 900 lux\n+ The magnetic field got stronger", p.changes.get(0).text);
        assertEquals(42, p.changes.get(0).moment);
        assertEquals(3.5, p.changes.get(0).x, 0.6); // five steps along
        assertEquals(7.0, p.changes.get(1).x, 0.8);
    }

    @Test public void theLineSurvivesBeingWrittenOut() {
        String line = Mapper.change(5, 7, "one\ttwo\nthree");
        assertEquals("K\t5\t7\tone two\\nthree", line);
        Mapper m = new Mapper();
        m.line(line);
        assertEquals("one two\nthree", m.picture(true).changes.get(0).text);
    }
}
