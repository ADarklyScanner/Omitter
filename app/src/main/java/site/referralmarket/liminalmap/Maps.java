package site.referralmarket.liminalmap;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPOutputStream;

/** The saved maps, newest first. */
final class Maps {
    private Maps() { }

    private static File folder(Context c) {
        File f = new File(c.getFilesDir(), "maps");
        f.mkdirs();
        return f;
    }

    static File unfinished(Context c) { return new File(c.getFilesDir(), "walking.gz"); }

    static List<File> all(Context c) {
        File[] files = folder(c).listFiles();
        List<File> list = new ArrayList<>(files == null ? new ArrayList<>() : Arrays.asList(files));
        list.sort((a, b) -> b.getName().compareTo(a.getName()));
        return list;
    }

    private static SharedPreferences names(Context c) { return c.getSharedPreferences("names", Context.MODE_PRIVATE); }

    static String name(Context c, File f) { return names(c).getString(f.getName(), "Map"); }

    static void rename(Context c, File f, String name) { names(c).edit().putString(f.getName(), name).apply(); }

    static void delete(Context c, File f) { if (f.delete()) names(c).edit().remove(f.getName()).apply(); }

    /** Keeps a finished walk, in place of the map it was added to if there was one. */
    static File keep(Context c, File walk, File old) {
        File to = old != null ? old : new File(folder(c), System.currentTimeMillis() + ".gz");
        if (!walk.renameTo(to)) return null;
        if (old == null) rename(c, to, DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date()));
        return to;
    }

    /**
     * Makes one new map out of several and leaves them as they were. Any that can't be told to be the same place are
     * left out and added to left. Null when no two of them belong together.
     */
    static File merge(Context c, List<File> files, List<File> left) {
        List<File> rest = new ArrayList<>(files);
        rest.sort((a, b) -> Long.compare(b.length(), a.length())); // the fullest is the best one to lay the others on
        while (rest.size() > 1) {
            File first = rest.remove(0), part = new File(c.getCacheDir(), "merging.gz");
            List<File> in = new ArrayList<>();
            try {
                Mapper.Picture whole = picture(first);
                Map<File, Mapper.Picture> others = new HashMap<>();
                for (File f : rest) others.put(f, picture(f));
                List<Same> ways = new ArrayList<>();
                for (File f : new ArrayList<>(rest)) {
                    Same way = Same.find(whole, others.get(f));
                    if (way.sure()) { in.add(f); ways.add(way); }
                }
                if (in.isEmpty()) { left.add(first); continue; }
                try (Writer out = new OutputStreamWriter(new GZIPOutputStream(new FileOutputStream(part)), StandardCharsets.UTF_8)) {
                    Lines.join(new FileInputStream(first), out, null);
                    for (int i = 0; i < in.size(); i++) Lines.join(new FileInputStream(in.get(i)), out, ways.get(i));
                }
                File to = new File(folder(c), System.currentTimeMillis() + ".gz");
                if (!part.renameTo(to)) return null;
                rename(c, to, name(c, first) + " + " + in.size());
                rest.removeAll(in);
                left.addAll(rest);
                return to;
            } catch (IOException e) {
                part.delete();
                return null;
            }
        }
        left.addAll(rest);
        return null;
    }

    private static Mapper.Picture picture(File f) throws IOException {
        Mapper m = new Mapper();
        Lines.read(new FileInputStream(f), m::line);
        return m.picture(true);
    }

    /** Writes one more line at the end of a saved map. The old file stays unless the new one is whole. */
    static boolean add(Context c, File map, String line) {
        File part = new File(c.getCacheDir(), "naming.gz");
        IOException[] failed = {null};
        try (Writer out = new OutputStreamWriter(new GZIPOutputStream(new FileOutputStream(part)), StandardCharsets.UTF_8)) {
            Lines.read(new FileInputStream(map), old -> { try { out.write(old + "\n"); } catch (IOException e) { failed[0] = e; } });
            out.write(line + "\n");
        } catch (IOException e) { failed[0] = e; }
        if (failed[0] == null && part.renameTo(map)) return true;
        part.delete();
        return false;
    }

    /** Makes a map of each stretch between the places the camera got lost, and keeps the whole walk too. The longest comes first. */
    static List<File> split(Context c, File whole) {
        List<File> made = new ArrayList<>();
        List<long[]> pieces = pieces(whole);
        long at = System.currentTimeMillis();
        for (int i = 0; i < pieces.size(); i++) {
            long[] piece = pieces.get(i);
            File part = new File(c.getCacheDir(), "splitting.gz"), to = new File(folder(c), at + i + ".gz");
            IOException[] failed = {null};
            try (Writer out = new OutputStreamWriter(new GZIPOutputStream(new FileOutputStream(part)), StandardCharsets.UTF_8)) {
                Lines.read(new FileInputStream(whole), line -> { try { if (!line.startsWith("N\t") && Breaks.in(line, piece)) out.write(line + "\n"); } catch (IOException e) { failed[0] = e; } });
            } catch (IOException e) { failed[0] = e; }
            if (failed[0] != null || !part.renameTo(to)) { part.delete(); continue; }
            rename(c, to, name(c, whole) + ", part " + (i + 1));
            made.add(to);
        }
        made.sort((a, b) -> Long.compare(b.length(), a.length()));
        return made;
    }

    static List<long[]> pieces(File f) {
        Breaks b = new Breaks();
        try { Lines.read(new FileInputStream(f), b::line); } catch (IOException e) { return new ArrayList<>(); }
        return b.pieces();
    }

    /** Adds a map from a file. Null when there is no map in it. */
    static File bring(Context c, InputStream from, String name) {
        File part = new File(c.getCacheDir(), "bringing.gz");
        boolean is = false;
        try (InputStream in = from; FileOutputStream out = new FileOutputStream(part)) {
            is = Lines.bring(in, out);
        } catch (IOException ignored) { }
        File to = new File(folder(c), System.currentTimeMillis() + ".gz");
        if (!is || !part.renameTo(to)) { part.delete(); return null; }
        rename(c, to, name);
        return to;
    }

    /** A walk the app never got to finish, after a crash or a dead battery. */
    static File rescue(Context c) {
        File f = unfinished(c);
        if (!f.exists()) return null;
        boolean[] walked = {f.length() > 20000}; // that much is never nothing
        if (!walked[0]) {
            try {
                Lines.read(new FileInputStream(f), line -> walked[0] |= line.startsWith("S") || line.startsWith("E"));
            } catch (IOException ignored) { }
        }
        if (!walked[0]) { f.delete(); return null; }
        return keep(c, f, null);
    }
}
