package site.referralmarket.fieldplay;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.function.BiConsumer;

/** Looking back at one moment: every reading from ten seconds before to five seconds after. */
final class MomentScreen {
    private MomentScreen() { }

    /** One reading over the saved stretch, with a line where the change was noticed. */
    private static final class Strip extends View {
        private static final float FROM = -10, TO = 5;
        private final float[] seconds, values;
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), mark = new Paint(), small = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float low = Float.MAX_VALUE, high = -Float.MAX_VALUE;

        Strip(Context context, float[] seconds, float[] values, boolean changed) {
            super(context);
            this.seconds = seconds;
            this.values = values;
            for (float v : values) if (!Float.isNaN(v)) { low = Math.min(low, v); high = Math.max(high, v); }
            line.setColor(changed ? Look.GOLD : 0xFF8FB8B2);
            line.setStrokeWidth(Look.dp(context, 1.5f));
            mark.setColor(Look.RED);
            mark.setStrokeWidth(Look.dp(context, 1));
            small.setColor(0xFFC9D9D4);
            small.setTextSize(Look.dp(context, 10));
            setBackground(Look.box(context, Look.CARD, changed ? Look.GOLD : 0x60D9B66F, 1));
        }

        private float x(float second) { return (second - FROM) / (TO - FROM) * getWidth(); }

        @Override protected void onDraw(Canvas canvas) {
            float pad = Look.dp(getContext(), 14), h = getHeight() - 2 * pad;
            float range = Math.max(high - low, 0.001f);
            canvas.drawLine(x(0), 0, x(0), getHeight(), mark);
            float px = 0, py = 0;
            boolean joined = false;
            for (int i = 0; i < values.length; i++) {
                if (Float.isNaN(values[i])) { joined = false; continue; }
                float cx = x(seconds[i]), cy = high == low ? getHeight() / 2f : pad + h - (values[i] - low) / range * h;
                if (joined) canvas.drawLine(px, py, cx, cy, line);
                px = cx; py = cy; joined = true;
            }
            float edge = Look.dp(getContext(), 12), text = small.getTextSize(), foot = getHeight() - Look.dp(getContext(), 5);
            canvas.drawText(String.format(Locale.US, "%.2f", high), edge, text + Look.dp(getContext(), 3), small);
            canvas.drawText(String.format(Locale.US, "%.2f", low), edge, foot, small);
            String after = "+5 s";
            canvas.drawText(after, getWidth() - small.measureText(after) - edge, foot, small);
        }
    }

    static void show(Activity activity, Recorder recorder, Clips clips, long id, BiConsumer<String, String> share) {
        if (recorder.recording(id)) { toast(activity, "Still recording it. Try again in a few seconds"); return; }
        Recorder.Moment m = recorder.load(id);
        if (m == null) { toast(activity, "These readings are no longer kept"); return; }

        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int side = Look.dp(activity, 12);
        box.setPadding(side, side, side, side);
        LinearLayout graphs = new LinearLayout(activity);
        graphs.setOrientation(LinearLayout.VERTICAL);
        if (clips.of(id).exists()) {
            Button play = Look.button(activity, "Play the sound");
            play.setOnClickListener(v -> clips.play(clips.of(id)));
            box.addView(play);
            SoundPicture picture = SoundPicture.of(activity, clips.of(id));
            if (picture != null) box.addView(picture, new LinearLayout.LayoutParams(-1, Look.dp(activity, 170)));
        }
        boolean[] all = {m.changed.isEmpty()}; // your own marks have no one reading to point at
        Button more = Look.button(activity, "Every reading");
        more.setOnClickListener(v -> {
            all[0] = !all[0];
            more.setText(all[0] ? "Only what changed" : "Every reading");
            fill(activity, graphs, m, all[0]);
        });
        if (!m.changed.isEmpty()) box.addView(more);
        box.addView(graphs);
        fill(activity, graphs, m, all[0]);

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(box);
        new AlertDialog.Builder(activity)
                .setTitle(new SimpleDateFormat("MMM d, HH:mm:ss", Locale.US).format(new Date(id)))
                .setView(scroll)
                .setPositiveButton("Close", null)
                .setNeutralButton("Share readings", (d, w) -> share.accept("Share readings", recorder.text(id)))
                .show();
    }

    private static void fill(Activity activity, LinearLayout graphs, Recorder.Moment m, boolean all) {
        graphs.removeAllViews();
        for (int pass = 0; pass < 2; pass++) { // what changed goes first
            for (int i = 0; i < m.names.length; i++) {
                boolean changed = false;
                for (String c : m.changed) changed |= m.names[i].equals(c) || m.names[i].startsWith(c + " (");
                if (changed != (pass == 0) || (!changed && !all)) continue;
                boolean any = false;
                for (float v : m.values[i]) any |= !Float.isNaN(v);
                if (!any) continue;
                TextView name = Look.text(activity, m.names[i], 13, changed ? Look.GOLD : Look.CREAM);
                name.setPadding(0, Look.dp(activity, 10), 0, Look.dp(activity, 3));
                graphs.addView(name);
                graphs.addView(new Strip(activity, m.seconds, m.values[i], changed),
                        new LinearLayout.LayoutParams(-1, Look.dp(activity, 96)));
            }
        }
    }

    private static void toast(Activity activity, String message) { Toast.makeText(activity, message, Toast.LENGTH_SHORT).show(); }
}
