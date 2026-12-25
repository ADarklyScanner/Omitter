package site.referralmarket.fieldplay;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/** Remembers every reading for a few seconds, and keeps the stretch around anything that changes. */
final class Recorder {
    private static final int BEFORE_MS = 10000, AFTER_MS = 5000, TOGETHER_MS = 2000, KEEP = 800, KEEP_OWN = 200;
    private static final int SLOTS = 180; // about 18 seconds, a little more than one moment needs

    /** One saved stretch. */
    static final class Moment {
        long id;
        final List<String> changed = new ArrayList<>(); // names of the readings that changed
        String[] names = new String[0];
        float[] seconds = new float[0];
        float[][] values = new float[0][]; // by reading, then by time; NaN where there was none
    }

    private static final class Pending {
        final long id;
        final List<String> changed = new ArrayList<>();
        boolean own = true; // nothing here but the phone probably sensing itself
        Pending(long id) { this.id = id; }
    }

    private final Watcher watcher;
    private final File folder, ownFolder; // kept apart so the many likely ones cannot push out the rest
    private final long[] times = new long[SLOTS];
    private final float[][] ring;
    private final List<Pending> pending = new ArrayList<>();
    private int next;

    Recorder(Context context, Watcher watcher) {
        this.watcher = watcher;
        folder = new File(context.getFilesDir(), "moments");
        folder.mkdirs();
        ownFolder = new File(context.getFilesDir(), "moments-own");
        ownFolder.mkdirs();
        ring = new float[SLOTS][watcher.signals.size()];
    }

    /** Called about ten times a second while watching. */
    void tick() {
        long now = System.currentTimeMillis();
        times[next] = now;
        for (int i = 0; i < ring[next].length; i++) ring[next][i] = watcher.signals.get(i).take();
        next = (next + 1) % SLOTS;
        while (!pending.isEmpty() && now - pending.get(0).id >= AFTER_MS) save(pending.remove(0));
    }

    /** Keeps the readings around now. Changes within two seconds of each other share one moment. */
    long mark(String signal, boolean own) {
        long now = System.currentTimeMillis();
        Pending last = pending.isEmpty() ? null : pending.get(pending.size() - 1);
        if (last == null || now - last.id > TOGETHER_MS) {
            last = new Pending(now);
            pending.add(last);
        }
        if (!signal.isEmpty() && !last.changed.contains(signal)) last.changed.add(signal);
        last.own &= own;
        return last.id;
    }

    /** Watching is ending: save what there is, then forget the rest. */
    void flush() {
        while (!pending.isEmpty()) save(pending.remove(0));
        Arrays.fill(times, 0);
    }

    boolean recording(long id) {
        for (Pending p : pending) if (p.id == id) return true;
        return false;
    }

    private File file(long id) {
        File main = new File(folder, id + ".tsv");
        return main.exists() ? main : new File(ownFolder, id + ".tsv");
    }

    /** A saved stretch, read by a screen that isn't the one recording. Null if it is gone. */
    static Moment load(Context context, long id) {
        File f = new File(new File(context.getFilesDir(), "moments"), id + ".tsv");
        if (!f.exists()) f = new File(new File(context.getFilesDir(), "moments-own"), id + ".tsv");
        String text = read(f);
        return text == null ? null : parse(id, text);
    }

    static void clear(Context context) {
        trim(new File(context.getFilesDir(), "moments"), 0);
        trim(new File(context.getFilesDir(), "moments-own"), 0);
    }

    private void save(Pending p) {
        try (PrintWriter out = new PrintWriter(new File(p.own ? ownFolder : folder, p.id + ".tsv"))) {
            out.println("changed\t" + String.join("\t", p.changed));
            StringBuilder line = new StringBuilder("seconds");
            for (Watcher.Signal s : watcher.signals) line.append('\t').append(s.name).append(s.unit.isEmpty() ? "" : " (" + s.unit + ")");
            out.println(line);
            for (int i = 0; i < SLOTS; i++) {
                int slot = (next + i) % SLOTS;
                long at = times[slot] - p.id;
                if (times[slot] == 0 || at < -BEFORE_MS || at > AFTER_MS) continue;
                line.setLength(0);
                line.append(String.format(Locale.US, "%.1f", at / 1000f));
                for (float v : ring[slot]) line.append('\t').append(Float.isNaN(v) ? "" : String.format(Locale.US, "%.3f", v));
                out.println(line);
            }
        } catch (IOException ignored) { }
        trim(folder, KEEP);
        trim(ownFolder, KEEP_OWN);
    }

    private static void trim(File folder, int keep) {
        File[] all = folder.listFiles();
        if (all == null || all.length <= keep) return;
        Arrays.sort(all, (a, b) -> a.getName().compareTo(b.getName()));
        for (int i = 0; i < all.length - keep; i++) all[i].delete();
    }

    /** The saved table as text, or null if it is gone. */
    String text(long id) { return read(file(id)); }

    private static String read(File file) {
        StringBuilder b = new StringBuilder();
        try (BufferedReader in = new BufferedReader(new FileReader(file))) {
            for (String line; (line = in.readLine()) != null; ) b.append(line).append('\n');
        } catch (IOException e) {
            return null;
        }
        return b.toString();
    }

    Moment load(long id) {
        String text = text(id);
        return text == null ? null : parse(id, text);
    }

    static Moment parse(long id, String text) {
        String[] lines = text.split("\n");
        if (lines.length < 2) return null;
        Moment m = new Moment();
        m.id = id;
        String[] changed = lines[0].split("\t", -1), head = lines[1].split("\t", -1);
        for (int i = 1; i < changed.length; i++) if (!changed[i].isEmpty()) m.changed.add(changed[i]);
        m.names = Arrays.copyOfRange(head, 1, head.length);
        m.seconds = new float[lines.length - 2];
        m.values = new float[m.names.length][lines.length - 2];
        for (int t = 0; t < m.seconds.length; t++) {
            String[] p = lines[t + 2].split("\t", -1);
            m.seconds[t] = Float.parseFloat(p[0]);
            for (int i = 0; i < m.names.length; i++) {
                m.values[i][t] = i + 1 >= p.length || p[i + 1].isEmpty() ? Float.NaN : Float.parseFloat(p[i + 1]);
            }
        }
        return m;
    }

    void clear() {
        trim(folder, 0);
        trim(ownFolder, 0);
    }
}
