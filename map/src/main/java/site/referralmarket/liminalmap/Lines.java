package site.referralmarket.liminalmap;

import java.io.BufferedReader;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;

/** Reads a saved walk, as far as it goes. A walk cut off by a crash or a dead battery ends in the middle of things. */
final class Lines {
    private Lines() { }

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
