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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

    private static final Pattern NEW = Pattern.compile("New in the last minute: (\\d+) Bluetooth and (\\d+) Wi-Fi");

    private Saved() { }

    private static SharedPreferences links(Context c) { return c.getSharedPreferences("records", Context.MODE_PRIVATE); }

    /** This timeline was kept while that map was walked. */
    public static void link(Context c, String record, File map) {
        if (record != null && map != null) links(c).edit().putString(record, map.getName()).apply();
    }

    private static String count(int n, String one) { return n + " " + one + (n == 1 ? "" : "s"); }

    /** True for a recording that came over from the linked phone. */
    static boolean theirs(Context c, File record) {
        return c.getSharedPreferences("theirs", Context.MODE_PRIVATE).contains("sessions/" + record.getName());
    }

    /** The other phone's recording that was running during this one, or null. */
    static File alongside(Context c, File record) {
        List<Timeline.Event> mine = Timeline.read(record);
        if (mine.isEmpty()) return null;
        File best = null;
        long most = 30_000; // half a minute together at the least
        for (File f : new Timeline(c).list()) {
            if (f.equals(record) || theirs(c, f) == theirs(c, record)) continue;
            List<Timeline.Event> other = Timeline.read(f);
            if (other.isEmpty()) continue;
            long both = Math.min(mine.get(mine.size() - 1).at, other.get(other.size() - 1).at) - Math.max(mine.get(0).at, other.get(0).at);
            if (both > most) { most = both; best = f; }
        }
        return best;
    }

    /** Newest first. */
    public static List<Record> all(Context c) {
        List<Record> out = new ArrayList<>();
        for (File f : new Timeline(c).list()) {
            List<Timeline.Event> events = Timeline.read(f);
            if (events.isEmpty()) continue;
            int changes = 0, marks = 0, listed = 0, counted = 0;
            for (Timeline.Event e : events) {
                if (e.kind.equals(Timeline.CHANGE)) changes++;
                if (e.kind.equals(Timeline.YOU)) marks++;
                if (!e.kind.equals(Timeline.DEVICE)) continue;
                listed++;
                Matcher m = NEW.matcher(e.text);
                if (m.matches()) counted += Integer.parseInt(m.group(1)) + Integer.parseInt(m.group(2));
            }
            int devices = counted > 0 ? counted : listed; // older recordings listed every one
            long from = events.get(0).at, to = events.get(events.size() - 1).at;
            long minutes = Math.round((to - from) / 60000.0);
            out.add(new Record(f, from,
                    (theirs(c, f) ? "Other phone, " : "") + new SimpleDateFormat("MMM d, HH:mm", Locale.US).format(new Date(from)) + ", " + (minutes < 1 ? "under a minute" : minutes + " min"),
                    count(changes, "change") + ", " + count(marks, "mark") + ", " + count(devices, "device"),
                    changes, links(c).getString(f.getName(), null)));
        }
        return out;
    }

    /** What stood out comes first; the full timeline is a tap further. */
    public static void open(Activity activity, Record record) {
        Clips clips = new Clips(activity);
        StoryScreen.show(activity, record.file,
                new SessionScreens(activity, record.file, id -> MomentScreen.show(activity, null, clips, id), () -> delete(activity, record))::open);
    }

    /** A dot on the map was tapped. */
    public static void moment(Activity activity, long moment, String text) {
        AlertDialog.Builder b = new AlertDialog.Builder(activity)
                .setTitle(new SimpleDateFormat("MMM d, HH:mm:ss", Locale.US).format(new Date(moment)))
                .setMessage(text)
                .setPositiveButton(R.string.s_close, null);
        if (Recorder.load(activity, moment) != null) {
            b.setNeutralButton(R.string.s_see_the_readings, (d, w) -> MomentScreen.show(activity, null, new Clips(activity), moment));
        }
        b.show();
    }

    /** The map is going, and what was noticed during it goes too. */
    public static void forget(Context c, File map) {
        for (Record r : all(c)) {
            if (!map.getName().equals(r.map)) continue;
            delete(c, r);
        }
    }

    public static void delete(Context c, Record record) {
        if (!record.file.delete()) return;
        Shelf.forget(c.getFilesDir(), record.file);
        links(c).edit().remove(record.file.getName()).apply();
    }

    /** Every timeline and its readings, but not the maps. */
    public static void deleteAll(Activity activity) {
        new Timeline(activity).clear();
        Recorder.clear(activity);
        links(activity).edit().clear().apply();
        Toast.makeText(activity, "Deleted", Toast.LENGTH_SHORT).show();
    }
}
