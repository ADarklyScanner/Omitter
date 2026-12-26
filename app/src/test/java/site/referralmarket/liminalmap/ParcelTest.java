package site.referralmarket.liminalmap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

import org.junit.Test;

public class ParcelTest {
    private static void put(File root, String path, int bytes, char with) throws IOException {
        File f = new File(root, path);
        f.getParentFile().mkdirs();
        try (OutputStream out = new FileOutputStream(f)) {
            for (int i = 0; i < bytes; i++) out.write(with);
        }
    }

    private static final class Side {
        final File root;
        final Map<String, Long> had = new HashMap<>();
        final Map<String, String> names = new HashMap<>(), called = new HashMap<>();
        Parcel.Done done;
        Side() throws IOException { root = Files.createTempDirectory("parcel").toFile(); }
    }

    private static void swap(Side a, Side b) throws Exception {
        PipedInputStream toA = new PipedInputStream(4096), toB = new PipedInputStream(4096); // small, as a radio is slow
        PipedOutputStream fromA = new PipedOutputStream(toB), fromB = new PipedOutputStream(toA);
        Exception[] failed = {null};
        Thread other = new Thread(() -> {
            try { b.done = Parcel.swap(b.root, toB, fromB, b.had, b.names, b.called, (n, of) -> { }); }
            catch (Exception e) { failed[0] = e; }
        });
        other.start();
        a.done = Parcel.swap(a.root, toA, fromA, a.had, a.names, a.called, (n, of) -> { });
        other.join(20000);
        if (failed[0] != null) throw failed[0];
    }

    @Test(timeout = 30000) public void eachGetsWhatTheOtherHasAndNothingTwice() throws Exception {
        Side a = new Side(), b = new Side();
        put(a.root, "sessions/100.tsv", 50_000, 'a');
        put(a.root, "maps/200.gz", 30_000, 'm');
        a.names.put("maps/200.gz", "Kitchen");
        put(b.root, "sessions/300.tsv", 70_000, 'b');
        put(b.root, "minutes/300.tsv", 100, 'b');
        put(b.root, "clips/1.wav", 100, 'c'); // not sent

        swap(a, b);
        assertEquals(1, a.done.recordings);
        assertEquals(1, b.done.recordings);
        assertEquals(1, b.done.maps);
        assertEquals("Kitchen", b.called.get("200.gz"));
        assertEquals(70_000, new File(a.root, "sessions/300.tsv").length());
        assertFalse(new File(a.root, "clips").exists());

        swap(a, b);
        assertEquals(0, a.done.sent);
        assertEquals(0, b.done.sent);

        put(a.root, "sessions/100.tsv", 60_000, 'a'); // it went on recording
        new File(a.root, "sessions/300.tsv").delete(); // thrown away here: stays away
        swap(a, b);
        assertEquals(1, a.done.sent);
        assertEquals(0, b.done.sent);
        assertEquals(60_000, new File(b.root, "sessions/100.tsv").length());
        assertFalse(new File(a.root, "sessions/300.tsv").exists());
    }

    @Test(timeout = 30000) public void whatIsYoursIsNeverWrittenOver() throws Exception {
        Side a = new Side(), b = new Side();
        put(a.root, "sessions/5.tsv", 10, 'a');
        put(b.root, "sessions/5.tsv", 20, 'b');
        swap(a, b);
        assertEquals(10, new File(a.root, "sessions/5.tsv").length());
        assertEquals(20, new File(b.root, "sessions/5.tsv").length());
    }
}
