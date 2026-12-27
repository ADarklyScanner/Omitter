package site.referralmarket.liminalmap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

import org.junit.Test;

public class FormatTest {
    private static Mapper read(File f) throws IOException {
        Mapper m = new Mapper();
        Lines.read(new FileInputStream(f), m::line);
        return m;
    }

    @Test public void theBuiltInMapsReadWhole() throws IOException {
        for (String name : new String[]{"example.map", "store.map"}) {
            assertEquals(name, 0, read(new File("src/main/assets", name)).unread());
        }
    }

    @Test public void damagedLinesAreCounted() {
        Mapper m = new Mapper();
        m.line(Mapper.header("49.0"));
        m.line("I\tsome phone");
        m.line("W");
        m.line("");
        assertEquals(0, m.unread());
        m.line("S\t100");       // cut off
        m.line("E\tnonsense");
        m.line("?\t1\t2");
        assertEquals(3, m.unread());
        assertFalse(m.picture(false).newer);
    }

    @Test public void aLaterFormatIsNoticed() {
        Mapper m = new Mapper();
        m.line("H\t" + (Mapper.FORMAT + 1) + "\t99.0");
        assertTrue(m.picture(false).newer);
    }

    @Test public void aFieldReadingWithItsDirectionReads() {
        Mapper m = new Mapper();
        String line = Mapper.magnet(100, new float[]{1, 0, 0}, 48.5, -40, 0.1, 1.25);
        assertTrue(line.endsWith("\t1.250"));
        m.line(line);
        assertEquals(0, m.unread());
    }
}
