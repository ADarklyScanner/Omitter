package site.referralmarket.liminalmap;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PushbackInputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Reads a saved walk, as far as it goes. A walk cut off by a crash or a dead battery ends in the middle of things. */
final class Lines {
    private Lines() { }

    private static final long MOST = 300_000_000; // letters; hours of walking, and an end to a file that never stops

    /** Copies a walk as it is. */
    static void copy(InputStream from, OutputStream to) throws IOException {
        Writer out = new BufferedWriter(new OutputStreamWriter(to, StandardCharsets.UTF_8));
        IOException[] failed = {null};
        read(from, line -> { try { out.write(line + "\n"); } catch (IOException e) { failed[0] = e; } });
        if (failed[0] != null) throw failed[0];
        out.flush();
    }

    /** Writes a whole map after whatever is there already, laid the given way, or as it is when that is null. */
    static void join(InputStream from, Writer out, Same way) throws IOException {
        IOException[] failed = {null};
        if (way != null) out.write(Mapper.join(way.x, way.y, way.turn) + "\n");
        read(from, line -> { try { out.write((way == null ? line : way.line(line)) + "\n"); } catch (IOException e) { failed[0] = e; } });
        if (failed[0] != null) throw failed[0];
    }

    /** Takes in a map from a shared zip, from the text inside one, or from the app's own kind of file. False when there is no map in it. */
    static boolean bring(InputStream from, OutputStream to) throws IOException {
        PushbackInputStream in = new PushbackInputStream(from, 2);
        int one = in.read(), two = in.read();
        if (two >= 0) in.unread(two);
        if (one >= 0) in.unread(one);
        InputStream text = in;
        if (one == 'P' && two == 'K') {
            ZipInputStream zip = new ZipInputStream(in);
            ZipEntry e = zip.getNextEntry();
            while (e != null && !e.getName().endsWith("map.txt")) e = zip.getNextEntry();
            if (e == null) return false;
            text = zip;
        } else if (one == 0x1f && two == 0x8b) text = new GZIPInputStream(in);
        Mapper trial = new Mapper(); // drawn once here, so a broken file is turned away and not opened again at every start
        long size = 0;
        try (Writer out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(to), StandardCharsets.UTF_8))) {
            BufferedReader lines = new BufferedReader(new InputStreamReader(text, StandardCharsets.UTF_8));
            for (String line; (line = lines.readLine()) != null; ) {
                if ((size += line.length() + 1) > MOST) return false;
                trial.line(line);
                out.write(line);
                out.write('\n');
            }
            Mapper.Picture p = trial.picture(true);
            return p.steps > 0 || p.echoes > 0;
        } catch (IOException e) {
            throw e;
        } catch (RuntimeException | OutOfMemoryError e) {
            return false;
        }
    }

    /** Copies a walk with every device's name and address swapped for a number, so a shared map can't say whose home it is. */
    static void nameless(InputStream from, OutputStream to) throws IOException { nameless(from, to, (kind, address, name) -> ""); }

    /** What you have called a device, or "" if nothing. */
    interface Yours { String call(String kind, String address, String name); }

    /** The same, except that a device you named yourself keeps the name you gave it. */
    static void nameless(InputStream from, OutputStream to, Yours yours) throws IOException {
        Map<String, Integer> known = new HashMap<>();
        Writer out = new BufferedWriter(new OutputStreamWriter(to, StandardCharsets.UTF_8));
        IOException[] failed = {null};
        read(from, line -> {
            String[] p = line.split("\t", -1);
            if (p[0].equals("D")) {
                if (p.length != 6) return; // cut off, so there is no telling what it holds
                Integer number = known.computeIfAbsent(p[2] + p[3], k -> known.size() + 1);
                String mine = yours.call(p[2], p[3], p[5]).replaceAll("[\\t\\r\\n]", " ");
                p[3] = "" + number;
                p[5] = !mine.isEmpty() ? mine : p[5].isEmpty() ? "" : p[2] + " " + number;
                line = String.join("\t", p);
            }
            try { out.write(line + "\n"); } catch (IOException e) { failed[0] = e; }
        });
        if (failed[0] != null) throw failed[0];
        out.flush();
    }

    static void read(InputStream from, Consumer<String> each) {
        try (InputStream whole = from; BufferedReader in = new BufferedReader(new InputStreamReader(
                new FilterInputStream(new GZIPInputStream(whole)) {
                    @Override public int read(byte[] b, int at, int most) {
                        try { return super.read(b, at, most); } catch (IOException cut) { return -1; }
                    }
                }, StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) each.accept(line);
        } catch (IOException ignored) { } // not even a beginning
    }
}
