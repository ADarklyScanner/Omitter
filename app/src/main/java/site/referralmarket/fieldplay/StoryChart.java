package site.referralmarket.fieldplay;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** One reading minute by minute, shaded where something was being put out, with a dot where it jumped. */
final class StoryChart extends View {
    private final Digest story;
    private final List<Integer> columns = new ArrayList<>(); // readings with enough minutes to draw
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int shown;

    StoryChart(Context context, Digest story) {
        super(context);
        this.story = story;
        setBackground(Look.box(context, Look.CARD, 0, 0));
        // the findings' readings first, so the chart opens on the one at the top
        for (Digest.Finding f : story.findings) add(story.minutes.column(f.reading));
        for (int i = 0; i < story.minutes.names.length; i++) add(i);
    }

    private void add(int column) {
        if (column < 0 || columns.contains(column)) return;
        int there = 0;
        for (float[] minute : story.minutes.values) if (!Float.isNaN(minute[column])) there++;
        if (there >= 2) columns.add(column);
    }

    boolean empty() { return columns.isEmpty(); }

    /** The name of what is drawn, with its range. */
    String label() {
        int column = columns.get(shown);
        float low = Float.MAX_VALUE, high = -Float.MAX_VALUE;
        for (float[] minute : story.minutes.values) {
            if (Float.isNaN(minute[column])) continue;
            low = Math.min(low, minute[column]);
            high = Math.max(high, minute[column]);
        }
        return story.minutes.names[column] + ", " + Rules.number(low) + " to " + Rules.number(high)
                + "\nShaded: outputs on. Dots: sudden changes. Tap the chart for the next reading.";
    }

    void next() {
        shown = (shown + 1) % columns.size();
        invalidate();
    }

    private float across(long at) {
        float edge = Look.dp(getContext(), 8);
        return edge + (at - story.from) / (float) Math.max(1, story.to - story.from) * (getWidth() - 2 * edge);
    }

    @Override protected void onDraw(Canvas canvas) {
        if (columns.isEmpty()) return;
        int column = columns.get(shown);
        float top = Look.dp(getContext(), 10), bottom = getHeight() - Look.dp(getContext(), 14);
        paint.setColor(0x33F4ECD8);
        for (long[] o : story.on) canvas.drawRect(across(o[0]), 0, Math.max(across(o[1]), across(o[0]) + 2), getHeight(), paint);
        float low = Float.MAX_VALUE, high = -Float.MAX_VALUE;
        for (float[] minute : story.minutes.values) {
            if (Float.isNaN(minute[column])) continue;
            low = Math.min(low, minute[column]);
            high = Math.max(high, minute[column]);
        }
        if (high - low < 0.001f) { low -= 0.5f; high += 0.5f; }
        paint.setColor(Look.GOLD);
        paint.setStrokeWidth(Look.dp(getContext(), 2));
        float lastX = Float.NaN, lastY = Float.NaN;
        for (int i = 0; i < story.minutes.at.size(); i++) {
            float v = story.minutes.values.get(i)[column];
            if (Float.isNaN(v)) { lastX = Float.NaN; continue; }
            float x = across(Math.min(story.to, story.minutes.at.get(i) + 30_000)), y = bottom - (v - low) / (high - low) * (bottom - top);
            canvas.drawCircle(x, y, Look.dp(getContext(), 2), paint);
            if (!Float.isNaN(lastX)) canvas.drawLine(lastX, lastY, x, y, paint);
            lastX = x;
            lastY = y;
        }
        paint.setColor(Look.CREAM);
        String reading = story.minutes.names[column];
        for (Digest.Jump j : story.jumps) {
            if (!j.clean() || !(reading.equals(j.reading) || reading.startsWith(j.reading + " ("))) continue;
            canvas.drawCircle(across(j.at), getHeight() - Look.dp(getContext(), 6), Look.dp(getContext(), 3), paint);
        }
    }
}
