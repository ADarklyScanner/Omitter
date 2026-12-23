package site.referralmarket.liminalmap;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;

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
