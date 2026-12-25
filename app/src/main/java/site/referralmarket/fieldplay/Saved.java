package site.referralmarket.fieldplay;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * The half of a saved recording that is not the map: what was noticed, and when. The map's list of saved
 * things shows these beside the maps, and opens them from here.
 */
public final class Saved {
    /** One timeline, and the map made during it if there is one. */
    public static final class Record {
        public final String title, detail;
        public final int changes;
        public final long at; // wall clock, when it began
        public final String map; // the map's file name, or null
        final File file;
        Record(File file, long at, String title, String detail, int changes, String map) {
            this.file = file; this.at = at; this.title = title; this.detail = detail; this.changes = changes; this.map = map;
        }
    }

    private Saved() { }

    private static SharedPreferences links(Context c) { return c.getSharedPreferences("records", Context.MODE_PRIVATE); }

    /** This timeline was kept while that map was walked. */
    public static void link(Context c, String record, File map) {
        if (record != null && map != null) links(c).edit().putString(record, map.getName()).apply();
    }

    private static String count(int n, String one) { return n + " " + one + (n == 1 ? "" : "s"); }

    /** Newest first. */
    public static List<Record> all(Context c) {
        List<Record> out = new ArrayList<>();
        for (File f : new Timeline(c).list()) {
            List<Timeline.Event> events = Timeline.read(f);
            if (events.isEmpty()) continue;
            int changes = 0, marks = 0, devices = 0;
            for (Timeline.Event e : events) {
                if (e.kind.equals(Timeline.CHANGE)) changes++;
                if (e.kind.equals(Timeline.YOU)) marks++;
                if (e.kind.equals(Timeline.DEVICE)) devices++;
            }
            long from = events.get(0).at, to = events.get(events.size() - 1).at;
            long minutes = Math.round((to - from) / 60000.0);
            out.add(new Record(f, from,
                    new SimpleDateFormat("MMM d, HH:mm", Locale.US).format(new Date(from)) + ", " + (minutes < 1 ? "under a minute" : minutes + " min"),
                    count(changes, "change") + ", " + count(marks, "mark") + ", " + count(devices, "device"),
                    changes, links(c).getString(f.getName(), null)));
        }
        return out;
    }

    public static void open(Activity activity, Record record) {
        Clips clips = new Clips(activity);
        new SessionScreens(activity, record.file, id -> MomentScreen.show(activity, null, clips, id), () -> delete(activity, record)).open();
    }

    /** A dot on the map was tapped. */
    public static void moment(Activity activity, long moment, String text) {
        AlertDialog.Builder b = new AlertDialog.Builder(activity)
                .setTitle(new SimpleDateFormat("MMM d, HH:mm:ss", Locale.US).format(new Date(moment)))
                .setMessage(text)
                .setPositiveButton("Close", null);
        if (Recorder.load(activity, moment) != null) {
            b.setNeutralButton("See the readings", (d, w) -> MomentScreen.show(activity, null, new Clips(activity), moment));
        }
        b.show();
    }

    /** The map is going, and what was noticed during it goes too. */
    public static void forget(Context c, File map) {
        for (Record r : all(c)) {
            if (!map.getName().equals(r.map)) continue;
            if (r.file.delete()) links(c).edit().remove(r.file.getName()).apply();
        }
    }

    public static void delete(Context c, Record record) {
        if (record.file.delete()) links(c).edit().remove(record.file.getName()).apply();
    }

    /** Every timeline and its readings, but not the maps. */
    public static void deleteAll(Activity activity) {
        new Timeline(activity).clear();
        Recorder.clear(activity);
        links(activity).edit().clear().apply();
        Toast.makeText(activity, "Deleted", Toast.LENGTH_SHORT).show();
    }
}
