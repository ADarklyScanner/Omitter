package site.referralmarket.fieldplay;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Where a recording's parts live. The full record of each one is in sessions/, its minute readings in minutes/ and
 * the devices it heard in devices/, all under the same number. When a full record gets too old to keep, its summary
 * stays in summaries/.
 */
final class Shelf {
    static final int FULL = 100, WARN = 90, SUMMARIES = 1000;

    private Shelf() { }

    private static String number(File session) { return session.getName().replaceAll("\\.tsv$", ""); }

    static File minutes(File root, String session) { return new File(new File(root, "minutes"), session); }

    static File devices(File root, String session) { return new File(new File(root, "devices"), session); }

    static List<String> lines(File file) {
        List<String> lines = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new FileReader(file))) {
            for (String line; (line = in.readLine()) != null; ) lines.add(line);
        } catch (IOException ignored) { }
        return lines;
    }

    static Digest digest(File root, File session) {
        return Digest.of(lines(session), lines(minutes(root, session.getName())), lines(devices(root, session.getName())));
    }

    static void append(File file, String line) {
        file.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(file, true)) {
            out.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) { }
    }

    static void write(File file, String text) {
        file.getParentFile().mkdirs();
        try (OutputStream out = new FileOutputStream(file)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) { }
    }

    /** The minute readings and devices go when their recording goes. */
    static void forget(File root, File session) {
        minutes(root, session.getName()).delete();
        devices(root, session.getName()).delete();
    }

    /** Keeps the newest full records. The older ones leave their summaries behind. */
    static void trim(File root, int full) {
        File[] all = new File(root, "sessions").listFiles();
        if (all == null || all.length <= full) return;
        Arrays.sort(all, (a, b) -> b.getName().compareTo(a.getName()));
        for (int i = full; i < all.length; i++) {
            File summary = new File(new File(root, "summaries"), number(all[i]) + ".txt");
            write(summary, digest(root, all[i]).export());
            if (!summary.isFile()) continue; // no room for the summary, so the record stays
            if (all[i].delete()) forget(root, all[i]);
        }
        File[] kept = new File(root, "summaries").listFiles();
        if (kept == null || kept.length <= SUMMARIES) return;
        Arrays.sort(kept, (a, b) -> a.getName().compareTo(b.getName()));
        for (int i = 0; i < kept.length - SUMMARIES; i++) kept[i].delete();
    }
}
