package site.referralmarket.fieldplay;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** One file per session, from Start watching to stop, with everything on the same clock. */
final class Timeline {
    static final String INFO = "INFO", OUTPUT = "OUTPUT", TEST = "TEST", CHANGE = "CHANGE", YOU = "YOU",
            DEVICE = "DEVICE", RESULT = "RESULT";

    static final class Event {
        final long at, moment; // moment is 0 when no readings were kept
        final String kind, text;
        Event(long at, String kind, long moment, String text) {
            this.at = at; this.kind = kind; this.moment = moment; this.text = text;
        }

        String line() { return at + "\t" + kind + "\t" + moment + "\t" + text.replace('\t', ' ').replace("\n", "\\n"); }

        static Event parse(String line) {
            String[] p = line.split("\t", 4);
            if (p.length < 4) return null;
            try {
                return new Event(Long.parseLong(p[0]), p[1], Long.parseLong(p[2]), p[3].replace("\\n", "\n"));
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    private final File folder;
    private File now;
    private String lastOutput = "";

    Timeline(Context context) {
        folder = new File(context.getFilesDir(), "sessions");
        folder.mkdirs();
    }

    boolean open() { return now != null; }

    /** The file being written, or null. */
    String name() { return now == null ? null : now.getName(); }

    void begin(String about) {
        if (now != null) return;
        now = new File(folder, System.currentTimeMillis() + ".tsv");
        lastOutput = "";
        add(INFO, 0, about);
        Shelf.trim(folder.getParentFile(), Shelf.FULL);
    }

    void end() {
        if (now == null) return;
        add(INFO, 0, "Stopped");
        now = null;
    }

    void add(String kind, long moment, String text) {
        if (now == null) return;
        try (FileOutputStream out = new FileOutputStream(now, true)) {
            out.write((new Event(System.currentTimeMillis(), kind, moment, text).line() + "\n").getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) { }
    }

    /** What the phone is putting out, noted only when it is different from before. */
    void output(Config c, boolean test) {
        String text = c.mask == 0 ? "Everything off" : "On: " + c.describe();
        if (text.equals(lastOutput) || (lastOutput.isEmpty() && c.mask == 0)) return;
        lastOutput = text;
        add(test ? TEST : OUTPUT, 0, text);
    }

    /** Newest first. */
    File[] list() {
        File[] all = folder.listFiles();
        if (all == null) return new File[0];
        Arrays.sort(all, (a, b) -> b.getName().compareTo(a.getName()));
        return all;
    }

    static List<Event> read(File file) {
        List<Event> events = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new FileReader(file))) {
            for (String line; (line = in.readLine()) != null; ) {
                Event e = Event.parse(line);
                if (e != null) events.add(e);
            }
        } catch (IOException ignored) { }
        return events;
    }

    /** Changes that share a moment become one entry, so things that happened together read together. */
    static List<Event> grouped(List<Event> events) {
        List<Event> out = new ArrayList<>();
        for (Event e : events) {
            int same = -1;
            if (e.kind.equals(CHANGE) && e.moment != 0) {
                for (int i = out.size() - 1; i >= 0 && same < 0; i--) {
                    if (out.get(i).kind.equals(CHANGE) && out.get(i).moment == e.moment) same = i;
                }
            }
            if (same < 0) { out.add(e); continue; }
            Event first = out.get(same);
            out.set(same, new Event(first.at, CHANGE, e.moment, first.text + "\n+ " + e.text));
        }
        return out;
    }

    /** Every recording but the one being made, and the summaries of the ones already gone. */
    void clear() {
        for (File f : list()) if (!f.equals(now) && f.delete()) Shelf.forget(folder.getParentFile(), f);
        File[] summaries = new File(folder.getParentFile(), "summaries").listFiles();
        if (summaries != null) for (File f : summaries) f.delete();
    }
}
