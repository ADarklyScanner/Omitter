package site.referralmarket.liminalmap;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;

/** Reads a saved walk, as far as it goes. A walk cut off by a crash or a dead battery ends in the middle of things. */
final class Lines {
    private Lines() { }

    /** Copies a walk with every device's name and address swapped for a number, so a shared map can't say whose home it is. */
    static void nameless(InputStream from, OutputStream to) throws IOException {
        Map<String, Integer> known = new HashMap<>();
        Writer out = new BufferedWriter(new OutputStreamWriter(to, StandardCharsets.UTF_8));
        IOException[] failed = {null};
        read(from, line -> {
            String[] p = line.split("\t", -1);
            if (p[0].equals("D")) {
                if (p.length != 6) return; // cut off, so there is no telling what it holds
                Integer number = known.computeIfAbsent(p[2] + p[3], k -> known.size() + 1);
                p[3] = "" + number;
                p[5] = p[5].isEmpty() ? "" : p[2] + " " + number;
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
