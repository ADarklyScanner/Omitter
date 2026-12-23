package site.referralmarket.fieldplay;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.LongConsumer;

/** The list of sessions, and one session as a timeline. */
final class SessionScreens {
    private final Activity activity;
    private final Timeline timeline;
    private final LongConsumer openMoment;
    private final BiConsumer<String, String> share;
    private final Runnable forget;

    SessionScreens(Activity activity, Timeline timeline, LongConsumer openMoment, BiConsumer<String, String> share, Runnable forget) {
        this.activity = activity;
        this.timeline = timeline;
        this.openMoment = openMoment;
        this.share = share;
        this.forget = forget;
    }

    private static String clock(long at, String pattern) { return new SimpleDateFormat(pattern, Locale.US).format(new Date(at)); }

    private static String count(int n, String one) { return n + " " + one + (n == 1 ? "" : "s"); }

    private static String title(List<Timeline.Event> events) {
        long from = events.get(0).at, to = events.get(events.size() - 1).at;
        long minutes = Math.round((to - from) / 60000.0);
        return clock(from, "MMM d, HH:mm") + ", " + (minutes < 1 ? "under a minute" : minutes + " min");
    }

    void show() {
        List<File> files = new ArrayList<>();
        List<String> rows = new ArrayList<>();
        for (File f : timeline.list()) {
            List<Timeline.Event> events = Timeline.read(f);
            if (events.isEmpty()) continue;
            int changes = 0, marks = 0, devices = 0;
            for (Timeline.Event e : events) {
                if (e.kind.equals(Timeline.CHANGE)) changes++;
                if (e.kind.equals(Timeline.YOU)) marks++;
                if (e.kind.equals(Timeline.DEVICE)) devices++;
            }
            files.add(f);
            rows.add(title(events) + "\n" + count(changes, "change") + ", " + count(marks, "mark") + ", " + count(devices, "device"));
        }
        if (files.isEmpty()) {
            Toast.makeText(activity, "No sessions yet", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(activity).setTitle("Sessions")
                .setItems(rows.toArray(new String[0]), (d, i) -> open(files.get(i)))
                .setNegativeButton("Close", null)
                .setNeutralButton("Delete all", (d, w) -> new AlertDialog.Builder(activity)
                        .setTitle("Delete every session and its readings?")
                        .setPositiveButton("Delete", (x, y) -> forget.run())
                        .setNegativeButton("Cancel", null)
                        .show())
                .show();
    }

    private static String row(Timeline.Event e) {
        String who = e.kind.equals(Timeline.YOU) ? "You: " : e.kind.equals(Timeline.RESULT) ? "Result: " : "";
        String together = e.text.contains("\n+ ") ? "At the same moment:\n" : "";
        return clock(e.at, "HH:mm:ss") + "  " + who + together + e.text + (e.moment != 0 ? "\u00A0›" : "");
    }

    private void open(File file) {
        List<Timeline.Event> events = Timeline.grouped(Timeline.read(file));
        if (events.isEmpty()) return;
        List<Timeline.Event> shown = new ArrayList<>();
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        Button filter = Look.button(activity, "");
        box.addView(filter);
        ListView view = new ListView(activity);
        box.addView(view, new LinearLayout.LayoutParams(-1, 0, 1));
        ArrayAdapter<String> rows = new ArrayAdapter<>(activity, android.R.layout.simple_list_item_1, new ArrayList<>());
        view.setAdapter(rows);
        boolean[] all = {false}; // devices and test steps are many, so they wait to be asked for
        Runnable fill = () -> {
            shown.clear();
            rows.clear();
            for (Timeline.Event e : events) {
                if (!all[0] && (e.kind.equals(Timeline.DEVICE) || e.kind.equals(Timeline.TEST))) continue;
                shown.add(e);
                rows.add(row(e));
            }
            filter.setText(all[0] ? "Hide devices and test steps" : "Show devices and test steps");
        };
        filter.setOnClickListener(v -> { all[0] = !all[0]; fill.run(); });
        fill.run();
        view.setOnItemClickListener((parent, v, i, id) -> {
            if (shown.get(i).moment != 0) openMoment.accept(shown.get(i).moment);
        });
        new AlertDialog.Builder(activity).setTitle(title(events))
                .setView(box)
                .setPositiveButton("Close", null)
                .setNeutralButton("Share", (d, w) -> {
                    StringBuilder b = new StringBuilder("Liminal session, ").append(title(events)).append('\n');
                    int from = Math.max(0, events.size() - 1500); // longer than this will not fit through Android's share
                    if (from > 0) b.append("Only the last 1,500 lines fit\n");
                    for (int i = from; i < events.size(); i++) b.append(row(events.get(i))).append('\n');
                    share.accept("Share session", b.toString());
                })
                .show();
    }
}
