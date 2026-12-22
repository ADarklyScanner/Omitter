package site.referralmarket.fieldplay;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/** Scrolling line of the most recent readings of one signal. */
final class Graph extends View {
    private final float[] points = new float[200];
    private int count;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);

    Graph(Context context) {
        super(context);
        line.setColor(Look.GOLD);
        line.setStrokeWidth(4);
        setBackground(Look.box(context, Look.CARD, 0x80D9B66F, 1));
    }

    void clear() { count = 0; invalidate(); }

    void add(float value) {
        if (count == points.length) System.arraycopy(points, 1, points, 0, --count);
        points[count++] = value;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        if (count < 2) return;
        float low = points[0], high = points[0];
        for (int i = 1; i < count; i++) { low = Math.min(low, points[i]); high = Math.max(high, points[i]); }
        if (high - low < 1) { float middle = (high + low) / 2; low = middle - 0.5f; high = middle + 0.5f; }
        float range = high - low, h = getHeight() - 8, step = getWidth() / (float) (points.length - 1);
        for (int i = 1; i < count; i++) {
            canvas.drawLine((i - 1) * step, 4 + h - (points[i - 1] - low) / range * h,
                    i * step, 4 + h - (points[i] - low) / range * h, line);
        }
    }
}
