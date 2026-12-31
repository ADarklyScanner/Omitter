package site.referralmarket.fieldplay;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.LongConsumer;

/** One session as a timeline. */
final class SessionScreens {
    private final Activity activity;
    private final File file;
    private final LongConsumer openMoment;
    private final Runnable delete;

    SessionScreens(Activity activity, File file, LongConsumer openMoment, Runnable delete) {
        this.delete = delete;
        this.activity = activity;
        this.file = file;
        this.openMoment = openMoment;
    }

    private static String clock(long at, String pattern) { return new SimpleDateFormat(pattern, Locale.US).format(new Date(at)); }

    private static String title(List<Timeline.Event> events) {
        long from = events.get(0).at, to = events.get(events.size() - 1).at;
        long minutes = Math.round((to - from) / 60000.0);
        return clock(from, "MMM d, HH:mm") + ", " + (minutes < 1 ? "under a minute" : minutes + " min");
    }

    private static String row(Timeline.Event e) {
        String who = e.kind.equals(Timeline.YOU) ? "You: " : e.kind.equals(Timeline.RESULT) ? "Result: " : "";
        String together = e.text.contains("\n+ ") ? "At the same moment:\n" : "";
        return clock(e.at, "HH:mm:ss") + "  " + who + together + e.text + (e.moment != 0 ? "\u00A0›" : "");
    }

    void open() {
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
                .setPositiveButton(R.string.s_close, null)
                .setNeutralButton(R.string.s_delete, (d, w) -> new AlertDialog.Builder(activity)
                        .setTitle(R.string.s_delete_this_timeline)
                        .setPositiveButton(R.string.s_delete, (x, y) -> delete.run())
                        .setNegativeButton(R.string.s_cancel, null)
                        .show())
                .show();
    }
}
