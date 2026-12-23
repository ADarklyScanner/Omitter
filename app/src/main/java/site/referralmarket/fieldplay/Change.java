package site.referralmarket.fieldplay;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;

/** Something that was noticed, what was running, and what a later check said. */
final class Change {
    static final String TESTING = "Testing now";
    final int signal; final String text; final Config suspect;
    String verdict; // null until checked
    long moment; // where the readings around it are kept, or 0

    Change(int signal, String text, Config suspect) { this.signal = signal; this.text = text; this.suspect = suspect; }

    /** The same for changes that say the same thing: same reading, same direction, same outputs. */
    String kind() {
        int end = text.indexOf('\n');
        return signal + ":" + suspect.mask + ":" + text.substring(Math.min(10, text.length()), end < 0 ? text.length() : end);
    }

    /** One of each kind, the newest. Your own marks and answers always stay. */
    static List<Change> distinct(List<Change> all) {
        List<Change> list = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Change c : all) {
            boolean yours = c.signal < 0 || (c.verdict != null && c.verdict.startsWith("You said"));
            if (yours || TESTING.equals(c.verdict) || seen.add(c.kind())) list.add(c);
        }
        return list;
    }

    private static String pack(String s) { return s.replace('\t', ' ').replace("\n", "\\n"); }

    /** One line. The signal is kept by name, so a different sensor list cannot mix them up. */
    String line(String signalName) {
        Config c = suspect;
        return pack(signalName) + "\t" + c.mask + "\t" + c.onMs + "\t" + c.offMs + "\t" + c.strength + "\t"
                + c.stereo + "\t" + c.color + "\t" + c.hz + "\t" + c.rightHz + "\t"
                + (verdict == null ? "" : pack(verdict)) + "\t" + pack(text) + "\t" + moment;
    }

    static void save(Context context, String file, List<Change> list, List<Watcher.Signal> signals) {
        try (PrintWriter out = new PrintWriter(new File(context.getFilesDir(), file))) {
            for (Change c : list) out.println(c.line(c.signal < 0 ? "" : signals.get(c.signal).name));
        } catch (IOException ignored) { }
    }

    static List<Change> load(Context context, String file, List<Watcher.Signal> signals) {
        List<Change> list = new ArrayList<>();
        File from = new File(context.getFilesDir(), file);
        if (!from.exists()) return list;
        try (BufferedReader in = new BufferedReader(new FileReader(from))) {
            for (String line; (line = in.readLine()) != null; ) {
                String[] p = line.split("\t", -1);
                if (p.length < 11) continue;
                int signal = Finder.MANUAL;
                for (int i = 0; i < signals.size(); i++) if (signals.get(i).name.equals(Rules.sensor(p[0]))) signal = i;
                if (signal == Finder.MANUAL && !p[0].isEmpty()) continue;
                Config c = new Config();
                c.mask = Integer.parseInt(p[1]); c.onMs = Integer.parseInt(p[2]); c.offMs = Integer.parseInt(p[3]);
                c.strength = Integer.parseInt(p[4]); c.stereo = Integer.parseInt(p[5]); c.color = Integer.parseInt(p[6]);
                c.hz = Double.parseDouble(p[7]); c.rightHz = Double.parseDouble(p[8]);
                Change change = new Change(signal, p[10].replace("\\n", "\n"), c);
                if (!p[9].isEmpty() && !p[9].startsWith("▶") && !p[9].equals(TESTING)) change.verdict = p[9].replace("\\n", "\n");
                if (p.length > 11) change.moment = Long.parseLong(p[11]);
                list.add(change);
            }
        } catch (IOException | NumberFormatException ignored) { }
        return list;
    }
}
