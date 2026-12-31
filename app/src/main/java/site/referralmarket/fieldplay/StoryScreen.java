package site.referralmarket.fieldplay;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** What stood out in one recording. */
final class StoryScreen {
    private StoryScreen() { }

    static void show(Activity activity, File session, Runnable timeline) {
        Digest story = Shelf.digest(activity.getFilesDir(), session);
        if (story.from == 0) return;
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int side = Look.dp(activity, 20);
        box.setPadding(side, Look.dp(activity, 8), side, 0);
        TextView card = new TextView(activity);
        card.setText(story.card());
        card.setTextSize(15);
        box.addView(card);
        StoryChart chart = new StoryChart(activity, story);
        chart.setContentDescription("Chart of the recording over time");
        if (!chart.empty()) {
            TextView label = new TextView(activity);
            label.setText(chart.label());
            label.setTextSize(13);
            label.setPadding(0, Look.dp(activity, 14), 0, Look.dp(activity, 6));
            box.addView(label);
            box.addView(chart, new LinearLayout.LayoutParams(-1, Look.dp(activity, 150)));
            chart.setOnClickListener(v -> { chart.next(); label.setText(chart.label()); });
        }
        Button earlier = Look.button(activity, activity.getString(R.string.s_other_recordings));
        LinearLayout.LayoutParams room = new LinearLayout.LayoutParams(-1, -2);
        room.topMargin = Look.dp(activity, 14);
        box.addView(earlier, room);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(R.string.s_what_stood_out)
                .setView(scroll)
                .setPositiveButton(R.string.s_full_timeline, (d, w) -> timeline.run())
                .setNeutralButton(R.string.s_share_summary, (d, w) -> share(activity, story))
                .setNegativeButton(R.string.s_compare_phones, (d, w) -> activity.startActivity(
                        new Intent(activity, Compare.class).putExtra(Compare.SESSION, session.getName())))
                .show();
        earlier.setOnClickListener(v -> {
            dialog.dismiss();
            others(activity);
        });
    }

    private static void others(Activity activity) {
        List<Saved.Record> records = Saved.all(activity);
        String[] rows = new String[records.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = records.get(i).title + "\n" + records.get(i).detail;
        new AlertDialog.Builder(activity).setTitle(R.string.s_recordings)
                .setItems(rows, (d, which) -> Saved.open(activity, records.get(which)))
                .show();
    }

    /** The summary alone, small enough to send anywhere. The full record goes with Share everything. */
    private static void share(Activity activity, Digest story) {
        String name = "Omitter summary " + new SimpleDateFormat("yyyy-MM-dd HHmm", Locale.US).format(new Date(story.from)) + ".txt";
        File file = ShareFile.place(activity, name);
        Shelf.write(file, Rules.nameless(story.export()));
        if (!file.isFile()) {
            Toast.makeText(activity, "Couldn't write it", Toast.LENGTH_LONG).show();
            return;
        }
        Uri address = ShareFile.address(activity, name);
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, address)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri("Omitter", address));
        activity.startActivity(Intent.createChooser(send, "Share summary"));
    }
}
