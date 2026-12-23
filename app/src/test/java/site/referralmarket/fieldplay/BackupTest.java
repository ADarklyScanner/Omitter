package site.referralmarket.fieldplay;

import static org.junit.Assert.*;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class BackupTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private static void put(File root, String name, String text) throws IOException {
        File f = new File(root, name);
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), text.getBytes(StandardCharsets.UTF_8));
    }

    private static String get(File root, String name) throws IOException {
        return new String(Files.readAllBytes(new File(root, name).toPath()), StandardCharsets.UTF_8);
    }

    private static byte[] zip(String... namesAndTexts) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (int i = 0; i < namesAndTexts.length; i += 2) {
                zip.putNextEntry(new ZipEntry(namesAndTexts[i]));
                zip.write(namesAndTexts[i + 1].getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    @Test public void everythingComesBack() throws IOException {
        File old = temp.newFolder(), fresh = temp.newFolder();
        put(old, "log.txt", "a line with a µ\n");
        put(old, "finds.tsv", "find");
        put(old, "sessions/1700000000000.tsv", "session");
        put(old, "moments-own/1700000000001.tsv", "readings");
        put(old, "clips/12-22 19.40.11.wav", "sound");
        Map<String, Object> settings = new HashMap<>();
        settings.put("app/auto", false);
        settings.put("app/sensitivity", 13);
        settings.put("app/favorites", new HashSet<String>());
        settings.put("known/keys", new HashSet<>(Arrays.asList("D|Wi-Fi|aa:bb", "N|Bluetooth|My buds")));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Backup.pack(old, settings, out, "31.0");

        put(fresh, "log.txt", "newer");
        put(fresh, "sessions/1800000000000.tsv", "newer");
        put(fresh, "changes.tsv", "newer");
        assertEquals(settings, Backup.unpack(new ByteArrayInputStream(out.toByteArray()), fresh));
        assertEquals("a line with a µ\n", get(fresh, "log.txt"));
        assertEquals("find", get(fresh, "finds.tsv"));
        assertEquals("session", get(fresh, "sessions/1700000000000.tsv"));
        assertEquals("readings", get(fresh, "moments-own/1700000000001.tsv"));
        assertEquals("sound", get(fresh, "clips/12-22 19.40.11.wav"));
        assertFalse(new File(fresh, "sessions/1800000000000.tsv").exists());
        assertFalse(new File(fresh, "changes.tsv").exists());
        assertFalse(new File(fresh, "incoming").exists());
    }

    @Test public void mapsAreAddedToTheOnesHere() throws IOException {
        File old = temp.newFolder(), fresh = temp.newFolder();
        put(old, "maps/1700000000000.gz", "a map");
        Map<String, Object> settings = new HashMap<>();
        settings.put("names/1700000000000.gz", "Upstairs");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Backup.pack(old, settings, out, "31.0");
        put(fresh, "maps/1800000000000.gz", "newer map");
        assertEquals(settings, Backup.unpack(new ByteArrayInputStream(out.toByteArray()), fresh));
        assertEquals("a map", get(fresh, "maps/1700000000000.gz"));
        assertEquals("newer map", get(fresh, "maps/1800000000000.gz"));
        Backup.unpack(new ByteArrayInputStream(zip("liminal.txt", "Liminal 31", "settings.tsv", "app/keep\ttrue\n")), fresh); // from before there were maps
        assertEquals("newer map", get(fresh, "maps/1800000000000.gz"));
    }

    @Test public void aWrongFileChangesNothing() throws IOException {
        File root = temp.newFolder();
        put(root, "log.txt", "mine");
        ByteArrayOutputStream whole = new ByteArrayOutputStream();
        File big = temp.newFolder();
        put(big, "log.txt", new String(new char[50000]).replace('\0', 'x') + Math.random());
        Backup.pack(big, new HashMap<>(), whole, "31.0");
        for (byte[] file : new byte[][]{"just text".getBytes(), new byte[0], zip("log.txt", "theirs"),
                zip("liminal.txt", "Liminal", "log.txt", "theirs"), Arrays.copyOf(whole.toByteArray(), 180)}) {
            try {
                Backup.unpack(new ByteArrayInputStream(file), root);
                fail("took a file it should not");
            } catch (IOException expected) { }
            assertEquals("mine", get(root, "log.txt"));
            assertFalse(new File(root, "incoming").exists());
        }
    }

    @Test public void nothingLandsOutside() throws IOException {
        File root = new File(temp.newFolder(), "files");
        Map<String, Object> settings = Backup.unpack(new ByteArrayInputStream(zip("liminal.txt", "Liminal",
                "settings.tsv", "app/sensitivity\tlots\napp/other\t1\napp/keep\ttrue\n",
                "../escaped.txt", "x", "sessions/../../escaped.txt", "x", "clips/../../../a.wav", "x", "other.txt", "x")), root);
        assertEquals(1, settings.size());
        assertEquals(true, settings.get("app/keep"));
        assertFalse(new File(root.getParentFile(), "escaped.txt").exists());
        assertFalse(new File(root, "other.txt").exists());
    }
}
