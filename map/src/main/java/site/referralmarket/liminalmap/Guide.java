package site.referralmarket.liminalmap;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** A little phone in the corner that moves as the real one does, over an outline of how to hold it. Green is right. */
final class Guide extends View {
    private static final int GREEN = 0xFF5FE08C, AMBER = 0xFFF2A65A;
    private static final double LOOK = Math.toRadians(40); // seen from behind and above
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private float[] pose;
    private boolean camera, good;
    private double hx = 0, hy = 1; // the way they face, kept while the phone points straight up or down

    Guide(Context context) {
        super(context);
        setContentDescription("Tilt guide");
    }

    /** Draws again only when the phone has really moved. */
    void show(float[] now, boolean camera) {
        if (now == null) return;
        if (pose != null && camera == this.camera) {
            double moved = 0;
            for (int i = 0; i < 6; i++) moved = Math.max(moved, Math.abs(now[i] - pose[i]));
            if (moved < 0.025) return;
        }
        pose = now.clone();
        this.camera = camera;
        double flat = Math.hypot(pose[0], pose[1]);
        if (flat > 0.35) { hx = pose[0] / flat; hy = pose[1] / flat; }
        boolean was = good;
        good = Hold.good(pose, camera, was);
        if (was != good) setContentDescription(good ? "Tilt guide, good" : "Tilt guide");
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        if (pose == null) return;
        float mx = getWidth() / 2f, my = getHeight() / 2f, size = Math.min(mx, my);
        int color = good ? GREEN : Look.mix(GREEN, AMBER, (float) Math.min(1, 0.35 + Hold.off(pose, camera) / 45));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xD90B0714);
        c.drawCircle(mx, my, size - 1, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Look.dp(getContext(), good ? 3 : 1.5f));
        paint.setColor(color);
        c.drawCircle(mx, my, size - Look.dp(getContext(), 2), paint);
        phone(c, pose, mx, my, size * 0.78f, color, true);
        phone(c, Hold.best(pose, camera, hx, hy), mx, my, size * 0.78f, 0x99E9E1F7, false); // on top, so it is never hidden
    }

    /** Across, up the screen and towards the eye. */
    private double[] seen(double x, double y, double z) {
        double right = x * hy - y * hx, ahead = x * hx + y * hy;
        return new double[]{right, z * Math.cos(LOOK) + ahead * Math.sin(LOOK), z * Math.sin(LOOK) - ahead * Math.cos(LOOK)};
    }

    private void phone(Canvas c, float[] p, float mx, float my, float size, int color, boolean solid) {
        double[] end = seen(p[0], p[1], p[2]), back = seen(p[3], p[4], p[5]);
        double[] side = {end[1] * back[2] - end[2] * back[1], end[2] * back[0] - end[0] * back[2], end[0] * back[1] - end[1] * back[0]};
        double[][] axes = {end, side, back};
        double[] half = {0.8, 0.4, 0.09};
        for (int axis = 0; axis < 3; axis++) for (int sign = -1; sign <= 1; sign += 2) {
            if (axes[axis][2] * sign <= 0) continue; // faces away
            int one = (axis + 1) % 3, two = (axis + 2) % 3;
            path.rewind();
            for (int k = 0; k < 4; k++) {
                int a = k == 1 || k == 2 ? 1 : -1, b = k >= 2 ? 1 : -1;
                double x = 0, y = 0;
                x = axes[axis][0] * sign * half[axis] + axes[one][0] * a * half[one] + axes[two][0] * b * half[two];
                y = axes[axis][1] * sign * half[axis] + axes[one][1] * a * half[one] + axes[two][1] * b * half[two];
                if (k == 0) path.moveTo(mx + (float) x * size, my - (float) y * size);
                else path.lineTo(mx + (float) x * size, my - (float) y * size);
            }
            path.close();
            if (solid) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Look.mix(Look.NIGHT, color, axis == 2 && sign < 0 ? 0.3f : 0.6f)); // the screen is the darker side
                c.drawPath(path, paint);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Look.dp(getContext(), solid ? 1.5f : 1));
            paint.setColor(color);
            c.drawPath(path, paint);
            if (solid && axis == 2 && sign > 0) { // the camera, up at the far end from the charging port
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Look.PALE);
                c.drawCircle(mx + (float) (back[0] * 0.09 - end[0] * 0.55 + side[0] * 0.18) * size,
                        my - (float) (back[1] * 0.09 - end[1] * 0.55 + side[1] * 0.18) * size, size * 0.09f, paint);
            }
        }
        if (!solid) return;
        paint.setStyle(Paint.Style.STROKE); // where the chirps go
        paint.setStrokeWidth(Look.dp(getContext(), 2.5f));
        paint.setColor(color);
        c.drawLine(mx + (float) end[0] * 0.86f * size, my - (float) end[1] * 0.86f * size, mx + (float) end[0] * 1.15f * size, my - (float) end[1] * 1.15f * size, paint);
    }
}
