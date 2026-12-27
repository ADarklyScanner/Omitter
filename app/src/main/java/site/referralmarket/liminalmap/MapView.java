package site.referralmarket.liminalmap;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** The map in 3D. Drag to spin, pinch to zoom, two fingers to slide, tap a spot to ask about it. */
final class MapView extends View {
    private Mapper.Picture picture = new Mapper.Picture();
    private String layer = Mapper.MAGNETIC, device = "";
    private boolean live;
    private static final double YAW = -0.5, TILT = 0.95;
    static final String[] VIEWS = {"Top", "Angle", "Side"};
    private static final double[] TILTS = {Math.PI / 2, TILT, 0.1}, TURNS = {0, 0.45, 0.45};
    private static final float TALL = 1.3f; // about as high as walls are heard
    interface Asked { void spot(float[] at); }
    Asked asked = at -> { };
    interface Opened { void change(Mapper.Dot c); }
    Opened opened = c -> { };
    interface Many { void changes(java.util.List<Mapper.Dot> all); }
    Many many = all -> { };
    Runnable explain = () -> { };

    // what can be drawn on top of the colours; only a few are on to begin with, so the colours can be seen
    static final String[] EXTRAS = {"Names", "Wall taps", "Changes noticed", "Walls as panels", "Echo dots", "Path walked", "Faint walls too"};
    static final boolean[] TO_START = {true, true, true, false, false, false, false};
    private static final int NAMES = 0, TAPS = 1, CHANGES = 2, PANELS = 3, ECHOES = 4, PATH = 5, FAINT = 6;
    final boolean[] extra = TO_START.clone();

    private View[] over = {}; // what lies on top of the map, which labels must stay clear of
    void keepClear(View... views) { over = views; }

    private MapView partner; // a second view of the same place, turned the same way
    private MapView leader;
    void share(MapView other) {
        partner = other;
        if (other != null) other.leader = this;
    }

    private static final class Tag { float x, y; String text; int color, rank; }
    private final List<Tag> tags = new ArrayList<>();
    private static final class Pile { float x, y; int taps; final List<Mapper.Dot> changes = new ArrayList<>(); }
    private final List<Pile> piles = new ArrayList<>();
    private final RectF key = new RectF(); // where the legend was drawn, to be tapped
    private final RectF corner = new RectF(); // the scale and the size
    private float[] real; // the lowest and highest really there, when the colours are stretched past them
    private float[] spot; // x, y, z of the one being asked about
    private double toYaw, toTilt;
    private boolean turning, moved;
    private float downX, downY;
    private double yaw = YAW, tilt = TILT, zoom = 1, slideX, slideY; // tilt: 0 from the side, a quarter turn from above
    private double cx, cy, cz, reach = 3;
    private double sinY, cosY, sinT, cosT, scale, midX, midY;
    private float[] pinned; // the layer the pins were worked out for
    private int[] pins;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), words = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final android.graphics.Matrix flat = new android.graphics.Matrix();
    private final ScaleGestureDetector pinch;
    private static final float LOW = 0.7f;
    private float lastX, lastY;
    private int fingers;
    private static final int SHADES = 8, SOLIDS = 4;
    private final float[][] batch = new float[SHADES * SOLIDS][256];
    private final int[] filled = new int[SHADES * SOLIDS];

    MapView(Context context) {
        super(context);
        words.setTextSize(Look.dp(context, 13));
        pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                zoom = Math.max(0.3, Math.min(12, zoom * d.getScaleFactor()));
                invalidate();
                return true;
            }
        });
    }

    private String name = ""; // of what is showing, for people

    void show(Mapper.Picture p, String layer, String device, String name, boolean live) {
        this.name = name;
        if (p == picture && layer.equals(this.layer) && device.equals(this.device) && live == this.live) return;
        boolean start = live != this.live || p.steps == 0 && picture.steps > 0 || picture.steps == 0;
        picture = p;
        if (start) again();
        this.layer = layer;
        this.device = device;
        this.live = live;
        fit();
        invalidate();
    }

    void again() { yaw = squared() + TURNS[1]; tilt = TILT; zoom = 1; slideX = slideY = 0; turning = false; ask(null); }

    /** The turn that puts the walls straight on the screen, with the long way up and down. */
    private double squared() {
        if (picture.room.lines.length == 0) return YAW - TURNS[1];
        double t = picture.room.longAcross ? -picture.room.along : Math.PI / 2 - picture.room.along;
        return Math.IEEEremainder(t, Math.PI); // whichever way around is the least change
    }

    /** Swings over to one of the ready-made views. */
    void look(int view) {
        toYaw = yaw + Math.IEEEremainder(squared() + TURNS[view] - yaw, Math.PI);
        toTilt = TILTS[view];
        zoom = 1; slideX = slideY = 0;
        turning = true;
        postOnAnimation(turn);
    }

    private final Runnable turn = new Runnable() {
        @Override public void run() {
            if (!turning) return;
            yaw += (toYaw - yaw) * 0.22;
            tilt += (toTilt - tilt) * 0.22;
            if (Math.abs(toYaw - yaw) + Math.abs(toTilt - tilt) < 0.004) { yaw = toYaw; tilt = toTilt; turning = false; }
            else postOnAnimation(this);
            invalidate();
        }
    };

    void forget() { ask(null); }

    private void ask(float[] at) {
        if (at == null && spot == null) return;
        spot = at;
        asked.spot(at);
        invalidate();
    }

    @Override public void invalidate() {
        super.invalidate();
        if (partner != null) partner.invalidate();
    }

    /** Keeps everything in view as it grows, until the person takes over. */
    private void fit() {
        float x1 = 1e9f, y1 = 1e9f, z1 = 1e9f, x2 = -1e9f, y2 = -1e9f, z2 = -1e9f;
        for (int pass = 0; pass < 2; pass++) {
            float[] v = pass == 0 ? picture.path : picture.shape.length > 400 ? picture.shape : picture.walls;
            int each = pass == 0 ? 3 : 4;
            for (int i = 0; i + 2 < v.length; i += each) {
                if (each == 4 && v[i + 3] < 0.15f) continue; // strays
                x1 = Math.min(x1, v[i]); x2 = Math.max(x2, v[i]);
                y1 = Math.min(y1, v[i + 1]); y2 = Math.max(y2, v[i + 1]);
                z1 = Math.min(z1, v[i + 2]); z2 = Math.max(z2, v[i + 2]);
            }
        }
        if (x2 < x1) return;
        double ease = live ? 0.2 : 1;
        cx += ((x1 + x2) / 2 - cx) * ease;
        cy += ((y1 + y2) / 2 - cy) * ease;
        cz += ((z1 + z2) / 2 - cz) * ease;
        double mx = (x1 + x2) / 2, my = (y1 + y2) / 2, wide = 0, tall = 0, s = Math.sin(squared() + TURNS[1]), c = Math.cos(squared() + TURNS[1]);
        for (int pass = 0; pass < 2; pass++) {
            float[] v = pass == 0 ? picture.path : picture.shape.length > 400 ? picture.shape : picture.walls;
            for (int i = 0; i + 2 < v.length; i += pass == 0 ? 3 : 4) {
                if (pass == 1 && v[i + 3] < 0.15f) continue;
                wide = Math.max(wide, Math.abs((v[i] - mx) * c - (v[i + 1] - my) * s));
                tall = Math.max(tall, Math.abs((v[i] - mx) * s + (v[i + 1] - my) * c) * Math.sin(TILT) + 1.2);
            }
        }
        double shape = getWidth() == 0 ? 1 : getHeight() / (double) getWidth();
        reach += (Math.max(2.5, Math.max(wide, tall / shape * Math.min(1, shape)) + 0.5) - reach) * ease;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (leader != null) return leader.onTouchEvent(e); // the two are the same size and move as one
        pinch.onTouchEvent(e);
        float x = 0, y = 0;
        int n = e.getPointerCount(), lifted = e.getActionMasked() == MotionEvent.ACTION_POINTER_UP ? e.getActionIndex() : -1, count = 0;
        for (int i = 0; i < n; i++) if (i != lifted) { x += e.getX(i); y += e.getY(i); count++; }
        x /= count; y /= count;
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { downX = x; downY = y; moved = false; turning = false; }
        if (count > 1 || Math.hypot(x - downX, y - downY) > Look.dp(getContext(), 10)) moved = true;
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE && count == fingers && moved) {
            if (count == 1) {
                yaw += (x - lastX) / getWidth() * 4;
                tilt = Math.max(0.05, Math.min(Math.PI / 2, tilt + (y - lastY) / getHeight() * 3));
            } else {
                slideX += x - lastX;
                slideY += y - lastY;
            }
            invalidate();
        }
        fingers = count;
        lastX = x; lastY = y;
        if (e.getActionMasked() == MotionEvent.ACTION_UP) { performClick(); if (!moved) tapped(x, y); }
        return true;
    }

    /** The coloured spot closest to a finger. */
    private void tapped(float x, float y) {
        if (key.contains(x, y)) { explain.run(); return; }
        Pile pile = null; // the dots are small, so they win over the floor under them
        double close = Math.pow(Look.dp(getContext(), 24), 2);
        for (Pile p : piles) {
            double dx = p.x - x, dy = p.y - y;
            if (!p.changes.isEmpty() && dx * dx + dy * dy <= close) { close = dx * dx + dy * dy; pile = p; }
        }
        if (pile != null) {
            ask(null);
            if (pile.changes.size() == 1) opened.change(pile.changes.get(0)); else many.changes(pile.changes);
            return;
        }
        float[] v = shown(chosen());
        if (v.length == 0) v = picture.magnetic;
        double least = Math.pow(Look.dp(getContext(), 36), 2);
        float[] best = null;
        for (int i = 0; i + 4 < v.length; i += 5) {
            double dx = sx(v[i], v[i + 1]) - x, dy = sy(v[i], v[i + 1], v[i + 2] - 1.1) - y;
            if (dx * dx + dy * dy < least) { least = dx * dx + dy * dy; best = new float[]{v[i], v[i + 1], v[i + 2]}; }
        }
        ask(best);
    }

    private Mapper.Device chosen() {
        for (Mapper.Device d : picture.devices) if ((d.kind + d.address).equals(device)) return d;
        return null;
    }

    private float[] shown(Mapper.Device chosen) { return chosen != null ? around(chosen) : picture.layer(layer); }

    private int[] ramp() {
        if (device.isEmpty()) {
            if (layer.equals(Signals.ALL)) return Look.MIXED;
            if (layer.equals(Mapper.MAGNETIC)) return Look.MAGNET;
            if (layer.equals(Mapper.HUM)) return Look.CURRENT;
            if (layer.equals(Mapper.SOUND) || layer.equals(Mapper.HIGH)) return Look.SOUND;
            if (layer.equals(Mapper.LIGHT)) return Look.GLOW;
        }
        return Look.RADIO;
    }

    @Override public boolean performClick() { return super.performClick(); }

    private float sx(double x, double y) { return (float) (midX + ((x - cx) * cosY - (y - cy) * sinY) * scale); }

    private float sy(double x, double y, double z) {
        return (float) (midY - (((x - cx) * sinY + (y - cy) * cosY) * sinT + (z - cz) * cosT) * scale);
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth(), h = getHeight();
        if (leader != null) {
            yaw = leader.yaw; tilt = leader.tilt; zoom = leader.zoom; slideX = leader.slideX; slideY = leader.slideY;
            cx = leader.cx; cy = leader.cy; cz = leader.cz; reach = leader.reach;
        }
        tags.clear();
        sinY = Math.sin(yaw); cosY = Math.cos(yaw); sinT = Math.sin(tilt); cosT = Math.cos(tilt);
        scale = Math.min(w, h) / 2.0 / reach * zoom;
        midX = w / 2.0 + slideX; midY = h / 2.0 + slideY;
        grid(c);
        Mapper.Device chosen = chosen();
        float[] v = shown(chosen);
        ground(c);
        // while walking, the echoes and path are how you see the map forming
        boolean echoes = live || extra[ECHOES] || picture.room.lines.length == 0;
        if (echoes) dots(c, picture.shape, 0xFF4A3685, 0xFF9A86D0, picture.cell * 0.9, -9, LOW); // carpets and shoes must not hide the colours
        float half = chosen != null ? 0.25f : v == picture.magnetic || v == picture.hum || v == picture.sound || v == picture.high ? 0.125f : 0.25f;
        float[] ends = floor(c, v, half);
        if (live || extra[PATH]) trail(c);
        if (echoes) {
            dots(c, picture.shape, 0xFF4A3685, 0xFF9A86D0, picture.cell * 0.9, LOW, 9);
            dots(c, picture.walls, 0xFF4A3685, 0xFFB9A8E6, 0.05, -9, 9);
        }
        walls(c);
        if (zoom > 4 && ends != null) figures(c, v);
        piles(c);
        if (ends != null) pins(v, ends, chosen);
        stayed(c);
        if (extra[NAMES]) names();
        if (chosen != null && chosen.place != null) ring(c, chosen);
        if (spot != null) spot(c);
        if (live) phone(c);
        key.setEmpty();
        legend(c, ends);
        overall(c, ruler(c));
        place(c);
    }

    /** Close in, each tile says its own number. */
    private void figures(Canvas c, float[] v) {
        if (layer.equals(Signals.ALL) && device.isEmpty()) return;
        float size = words.getTextSize();
        words.setTextSize(Look.dp(getContext(), 10));
        words.setTextAlign(Paint.Align.CENTER);
        words.setColor(0xFFFFFFFF);
        words.setShadowLayer(3, 0, 0, 0xFF000000);
        String form = device.isEmpty() && layer.equals(Mapper.HUM) ? "%.1f" : "%.0f";
        float gap = Look.dp(getContext(), 30);
        List<float[]> done = new ArrayList<>();
        next:
        for (int i = 0; i + 4 < v.length; i += 5) {
            float x = sx(v[i], v[i + 1]), y = sy(v[i], v[i + 1], v[i + 2] - 1.1);
            if (x < 0 || x > getWidth() || y < 0 || y > getHeight()) continue;
            for (float[] d : done) if (Math.abs(d[0] - x) < gap && Math.abs(d[1] - y) < gap / 2) continue next;
            done.add(new float[]{x, y});
            c.drawText(String.format(Locale.US, form, v[i + 3]), x, y + size / 3, words);
        }
        words.clearShadowLayer();
        words.setTextSize(size);
    }

    /** Wall taps and changes, with those that would sit on each other gathered into one numbered dot. */
    private void piles(Canvas c) {
        piles.clear();
        float[] t = picture.taps;
        if (extra[TAPS]) for (int i = 0; i + 2 < t.length; i += 3) pile(sx(t[i], t[i + 1]), sy(t[i], t[i + 1], t[i + 2]), null);
        if (extra[CHANGES]) for (Mapper.Dot k : picture.changes) pile(sx(k.x, k.y), sy(k.x, k.y, k.z - 1.1), k);
        float size = words.getTextSize();
        for (Pile p : piles) {
            int n = p.taps + p.changes.size();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xE60B0714);
            c.drawCircle(p.x, p.y, Look.dp(getContext(), n > 1 ? 9 : p.changes.isEmpty() ? 4 : 7), paint);
            paint.setColor(p.changes.isEmpty() ? 0xFFFFC94A : 0xFF3FD9C0);
            c.drawCircle(p.x, p.y, Look.dp(getContext(), n > 1 ? 8 : p.changes.isEmpty() ? 2.5f : 5), paint);
            if (n < 2) continue;
            words.setTextSize(Look.dp(getContext(), 10));
            words.setTextAlign(Paint.Align.CENTER);
            words.setColor(0xFF0B0714);
            c.drawText(n > 99 ? "99+" : "" + n, p.x, p.y + Look.dp(getContext(), 3.5f), words);
            words.setTextSize(size);
        }
    }

    private void pile(float x, float y, Mapper.Dot change) {
        float near = Look.dp(getContext(), 18);
        Pile into = null;
        for (Pile p : piles) {
            if (p.changes.isEmpty() == (change == null) && Math.abs(p.x - x) < near && Math.abs(p.y - y) < near) { into = p; break; }
        }
        if (into == null) {
            into = new Pile();
            into.x = x; into.y = y;
            piles.add(into);
        }
        if (change == null) into.taps++; else into.changes.add(change);
    }

    private void tag(float x, float y, String text, int color, int rank) {
        Tag t = new Tag();
        t.x = x; t.y = y; t.text = text; t.color = color; t.rank = rank;
        tags.add(t);
    }

    /**
     * Labels go on last, the most telling first, each only where it covers no other label and nothing lying over
     * the map. Far out there are only a few; closer in, more. A name left off keeps a small dot.
     */
    private void place(Canvas c) {
        Collections.sort(tags, (a, b) -> a.rank - b.rank);
        List<RectF> taken = new ArrayList<>();
        for (View v : over) if (v != null && v.getVisibility() == VISIBLE) taken.add(new RectF(v.getLeft(), v.getTop(), v.getRight(), v.getBottom()));
        if (!key.isEmpty()) taken.add(key);
        taken.add(corner);
        float dot = Look.dp(getContext(), 9);
        for (Pile p : piles) taken.add(new RectF(p.x - dot, p.y - dot, p.x + dot, p.y + dot));
        int most = zoom < 1.6 ? 3 : zoom < 3 ? 7 : 99, done = 0;
        for (Tag t : tags) {
            if (done < most && fitted(c, t, taken)) { done++; continue; }
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(t.color);
            c.drawCircle(t.x, t.y, Look.dp(getContext(), 3), paint);
        }
    }

    /** Above the spot, else below it, else off to one side. */
    private boolean fitted(Canvas c, Tag t, List<RectF> taken) {
        float wide = words.measureText(t.text), tall = words.getTextSize(), pad = Look.dp(getContext(), 6), up = Look.dp(getContext(), 26);
        float[][] tries = {{0, -up}, {0, up + tall}, {wide / 2 + up, -up / 3}, {-wide / 2 - up, -up / 3}, {0, -up * 2.3f}};
        for (float[] by : tries) {
            float x = Math.max(wide / 2 + pad, Math.min(getWidth() - wide / 2 - pad, t.x + by[0]));
            float y = Math.max(tall + pad, Math.min(getHeight() - pad, t.y + by[1]));
            RectF box = new RectF(x - wide / 2 - pad, y - tall - pad / 2, x + wide / 2 + pad, y + pad);
            boolean free = true;
            for (RectF other : taken) free &= !RectF.intersects(box, other);
            if (!free) continue;
            taken.add(box);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Look.dp(getContext(), 1.5f));
            paint.setColor(t.color);
            c.drawLine(t.x, t.y, Math.max(box.left, Math.min(box.right, t.x)), Math.max(box.top, Math.min(box.bottom, t.y)), paint);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xE60B0714);
            c.drawRoundRect(box, pad, pad, paint);
            words.setColor(t.color);
            words.setTextAlign(Paint.Align.CENTER);
            c.drawText(t.text, x, y, words);
            return true;
        }
        return false;
    }

    /** The walls as thin outlines, or as see-through panels up to about where they were heard. */
    private void walls(Canvas c) {
        float[] v = picture.room.lines;
        for (int i = 0; i + 5 < v.length; i += 6) {
            float x1 = sx(v[i], v[i + 1]), x2 = sx(v[i + 2], v[i + 3]);
            float a1 = sy(v[i], v[i + 1], v[i + 4]), a2 = sy(v[i + 2], v[i + 3], v[i + 4]);
            float b1 = sy(v[i], v[i + 1], v[i + 4] + TALL), b2 = sy(v[i + 2], v[i + 3], v[i + 4] + TALL);
            float solid = Math.min(1, v[i + 5] * 1.3f);
            if (v[i + 5] < 0.25f && !extra[FAINT] && !live) continue;
            if (!extra[PANELS]) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setStrokeWidth(Look.dp(getContext(), 2));
                paint.setColor(0xE9E1F7 | (int) (90 + 150 * solid) << 24);
                c.drawLine(x1, a1, x2, a2, paint);
                if (tilt < 1.35) { // seen at a slant, a faint top edge and ends say how the walls stand
                    paint.setStrokeWidth(Look.dp(getContext(), 1));
                    paint.setColor(0xE9E1F7 | (int) (25 + 45 * solid) << 24);
                    c.drawLine(x1, b1, x2, b2, paint);
                    c.drawLine(x1, a1, x1, b1, paint);
                    c.drawLine(x2, a2, x2, b2, paint);
                }
                paint.setStrokeCap(Paint.Cap.BUTT);
                continue;
            }
            path.rewind();
            path.moveTo(x1, a1); path.lineTo(x2, a2); path.lineTo(x2, b2); path.lineTo(x1, b1); path.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xCDBBF7 | (int) (24 + 40 * solid) << 24);
            c.drawPath(path, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Look.dp(getContext(), 1));
            paint.setColor(0xE9E1F7 | (int) (50 + 60 * solid) << 24);
            c.drawPath(path, paint);
            paint.setStrokeWidth(Look.dp(getContext(), 2.5f));
            paint.setColor(0xE9E1F7 | (int) (90 + 150 * solid) << 24);
            c.drawLine(x1, b1, x2, b2, paint);
        }
    }

    private void spot(Canvas c) {
        float x = sx(spot[0], spot[1]), y = sy(spot[0], spot[1], spot[2] - 1.1);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Look.dp(getContext(), 4));
        paint.setColor(0xE60B0714);
        c.drawCircle(x, y, Look.dp(getContext(), 11), paint);
        paint.setStrokeWidth(Look.dp(getContext(), 2));
        paint.setColor(0xFFFFFFFF);
        c.drawCircle(x, y, Look.dp(getContext(), 11), paint);
    }

    /** The scale, bottom right. Gives back where its left edge is. */
    private float ruler(Canvas c) {
        double feet = 3, most = getWidth() * 0.3;
        for (double f : new double[]{1, 3, 10, 30, 100}) if (f / 3.281 * scale <= most) feet = f;
        float wide = (float) (feet / 3.281 * scale), pad = Look.dp(getContext(), 12), x = getWidth() - pad, y = getHeight() - pad, up = Look.dp(getContext(), 4);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Look.dp(getContext(), 1.5f));
        paint.setColor(Look.DIM);
        c.drawLine(x - wide, y, x, y, paint);
        c.drawLine(x - wide, y - up, x - wide, y, paint);
        c.drawLine(x, y - up, x, y, paint);
        words.setColor(Look.DIM);
        words.setTextAlign(Paint.Align.RIGHT);
        String text = Math.round(feet) + " ft";
        c.drawText(text, x, y - up * 1.5f, words);
        return x - Math.max(wide, words.measureText(text));
    }

    /** How big the whole place is, along its walls, beside the scale. Names keep clear of both. */
    private void overall(Canvas c, float scaleLeft) {
        float pad = Look.dp(getContext(), 12), right = scaleLeft - pad;
        corner.set(scaleLeft, getHeight() - pad - words.getTextSize() * 2, getWidth(), getHeight());
        long longer = Math.round(picture.room.size[0] * 3.281), shorter = Math.round(picture.room.size[1] * 3.281);
        if (longer < 5 || shorter < 1) return;
        String text = longer + " × " + shorter + " ft";
        words.setColor(Look.PALE);
        words.setTextAlign(Paint.Align.RIGHT);
        c.drawText(text, right, getHeight() - pad, words);
        corner.left = right - words.measureText(text);
    }

    private void grid(Canvas c) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1);
        int r = (int) Math.ceil(reach) + 1;
        double x0 = Math.round(cx), y0 = Math.round(cy), z = picture.path.length > 2 ? picture.path[2] : 0;
        for (int i = -r; i <= r; i++) {
            paint.setColor(0xA99BC4 | (int) (34 * Math.max(0, 1 - Math.abs(i) / (r + 0.5))) << 24); // fades out with distance
            c.drawLine(sx(x0 + i, y0 - r), sy(x0 + i, y0 - r, z), sx(x0 + i, y0 + r), sy(x0 + i, y0 + r, z), paint);
            c.drawLine(sx(x0 - r, y0 + i), sy(x0 - r, y0 + i, z), sx(x0 + r, y0 + i), sy(x0 + r, y0 + i, z), paint);
        }
    }

    /** One device's strength where it was heard, in half metre spots. */
    private static float[] around(Mapper.Device d) {
        java.util.Map<Long, float[]> spots = new java.util.HashMap<>();
        for (int i = 0; i + 3 < d.heard.length; i += 4) {
            long a = Math.round(d.heard[i] * 2), b = Math.round(d.heard[i + 1] * 2), k = Math.round(d.heard[i + 2] / 2);
            float[] s = spots.computeIfAbsent((a + 4096) << 32 | (b + 4096) << 8 | k + 64, key -> new float[]{a / 2f, b / 2f, 0, 0, 0});
            s[2] += d.heard[i + 2]; s[3] += d.heard[i + 3]; s[4]++;
        }
        float[] out = new float[spots.size() * 5];
        int n = 0;
        for (float[] s : spots.values()) {
            out[n++] = s[0]; out[n++] = s[1]; out[n++] = s[2] / s[4]; out[n++] = s[3] / s[4]; out[n++] = Math.min(1, 0.4f + s[4] * 0.1f);
        }
        return out;
    }

    private void lean() {
        // flat tiles all lean the same way, so the canvas leans instead and each is a plain rectangle
        flat.setValues(new float[]{(float) (cosY * scale), (float) (-sinY * scale), (float) (midX - (cx * cosY - cy * sinY) * scale),
                (float) (-sinY * sinT * scale), (float) (-cosY * sinT * scale), (float) (midY + (cx * sinY + cy * cosY) * sinT * scale), 0, 0, 1});
    }

    /** The floor the camera saw, which is the outline of the place. */
    private void ground(Canvas c) {
        float[] v = picture.ground;
        if (v.length == 0) return;
        lean();
        c.save();
        c.concat(flat);
        paint.setStyle(Paint.Style.FILL);
        paint.setAntiAlias(false);
        paint.setColor(0xFF1C1433);
        for (int i = 0; i + 2 < v.length; i += 3) {
            double up = (v[i + 2] - cz) * cosT / sinT; // higher looks further away
            float x = (float) (v[i] + up * sinY), y = (float) (v[i + 1] + up * cosY);
            c.drawRect(x - 0.08f, y - 0.08f, x + 0.08f, y + 0.08f, paint);
        }
        if (live) unwalked(c, v);
        paint.setAntiAlias(true);
        c.restore();
    }

    /** Checks over floor the camera has seen but nobody has been to yet. */
    private void unwalked(Canvas c, float[] ground) {
        java.util.Set<Long> been = new java.util.HashSet<>();
        float[] p = picture.path;
        for (int i = 0; i + 2 < p.length; i += 3) {
            long a = Math.round(p[i] * 2.0), b = Math.round(p[i + 1] * 2.0);
            for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) been.add((a + dx) << 20 ^ (b + dy));
        }
        paint.setColor(0xFF4B3380);
        for (int i = 0; i + 2 < ground.length; i += 3) {
            float x = ground[i], y = ground[i + 1];
            if (((int) Math.floor(x * 4) + (int) Math.floor(y * 4) & 1) == 0) continue;
            if (!been.contains((long) Math.round(x * 2.0) << 20 ^ Math.round(y * 2.0))) c.drawRect(x - 0.07f, y - 0.07f, x + 0.07f, y + 0.07f, paint);
        }
    }

    /** The phone that was left in one place, with how sure that is. */
    private void stayed(Canvas c) {
        float[] s = picture.stay;
        if (s == null) return;
        double z = s[2] - 1.1, r = Math.max(0.15, s[3]);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Look.dp(getContext(), 2));
        paint.setColor(0xFF9BF1FF);
        path.rewind();
        for (int i = 0; i <= 40; i++) {
            double x = s[0] + r * Math.cos(i * Math.PI / 20), y = s[1] + r * Math.sin(i * Math.PI / 20);
            if (i == 0) path.moveTo(sx(x, y), sy(x, y, z)); else path.lineTo(sx(x, y), sy(x, y, z));
        }
        c.drawPath(path, paint);
        String far = Float.isNaN(picture.apart) ? "" : ", " + Ranging.feet(picture.apart);
        tag(sx(s[0], s[1]), sy(s[0], s[1], z), "Other phone" + far, 0xFF9BF1FF, 1);
    }

    private void names() {
        for (Mapper.Named n : picture.names) tag(sx(n.x, n.y), sy(n.x, n.y, n.z - 1.1), n.text, Look.PALE, 4);
    }

    /** The place from straight above with only its floor, walls and names, filling the space. */
    void plan(Canvas c, String title) {
        double wasYaw = yaw, wasTilt = tilt, wasZoom = zoom, wasX = slideX, wasY = slideY, wasCx = cx, wasCy = cy, wasCz = cz, wasReach = reach;
        int w = getWidth(), h = getHeight();
        yaw = squared(); tilt = Math.PI / 2; zoom = 1; slideX = slideY = 0;
        sinY = Math.sin(yaw); cosY = Math.cos(yaw); sinT = 1; cosT = 0;
        double x1 = 1e9, x2 = -1e9, y1 = 1e9, y2 = -1e9;
        float[][] all = {picture.room.lines, picture.path};
        for (int pass = 0; pass < 2; pass++) {
            float[] v = all[pass];
            for (int i = 0; i + 2 < v.length; i += pass == 0 ? 6 : 3) for (int end = 0; end < (pass == 0 ? 4 : 2); end += 2) {
                double x = v[i + end] * cosY - v[i + end + 1] * sinY, y = v[i + end] * sinY + v[i + end + 1] * cosY;
                x1 = Math.min(x1, x); x2 = Math.max(x2, x); y1 = Math.min(y1, y); y2 = Math.max(y2, y);
            }
        }
        for (Mapper.Named n : picture.names) { // a named spot off to one side stays on the page
            double x = n.x * cosY - n.y * sinY, y = n.x * sinY + n.y * cosY;
            x1 = Math.min(x1, x); x2 = Math.max(x2, x); y1 = Math.min(y1, y); y2 = Math.max(y2, y);
        }
        if (x2 < x1) x1 = x2 = y1 = y2 = 0;
        double mx = (x1 + x2) / 2, my = (y1 + y2) / 2, fits = Math.min(w * 0.86 / Math.max(2, x2 - x1), h * 0.78 / Math.max(2, y2 - y1));
        cx = mx * cosY + my * sinY;
        cy = -mx * sinY + my * cosY;
        cz = picture.path.length > 2 ? picture.path[2] : 0;
        reach = Math.min(w, h) / 2.0 / fits;
        scale = fits; midX = w / 2.0; midY = h / 2.0;
        ground(c);
        dots(c, picture.walls, 0xFF4A3685, 0xFF8F7BC4, 0.04, -9, 9);
        float[] v = picture.room.lines;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(Look.dp(getContext(), 3.5f));
        paint.setColor(Look.PALE);
        for (int i = 0; i + 5 < v.length; i += 6) c.drawLine(sx(v[i], v[i + 1]), sy(v[i], v[i + 1], v[i + 4]), sx(v[i + 2], v[i + 3]), sy(v[i + 2], v[i + 3], v[i + 4]), paint);
        paint.setStrokeCap(Paint.Cap.BUTT);
        tags.clear();
        names();
        List<RectF> taken = new ArrayList<>();
        for (Tag t : tags) if (!fitted(c, t, taken)) label(c, t.x, t.y, t.text, t.color); // every name is on the printed plan
        words.setColor(Look.PALE);
        words.setTextAlign(Paint.Align.LEFT);
        float pad = Look.dp(getContext(), 14);
        c.drawText(title, pad, pad + words.getTextSize(), words);
        ruler(c);
        yaw = wasYaw; tilt = wasTilt; zoom = wasZoom; slideX = wasX; slideY = wasY; cx = wasCx; cy = wasCy; cz = wasCz; reach = wasReach;
        invalidate();
    }

    /** Coloured tiles. Gives back the lowest and highest colour values, or null when there is nothing. */
    private float[] floor(Canvas c, float[] v, float half) {
        int n = v.length / 5;
        if (n == 0) return null;
        float[] sorted = new float[n];
        for (int i = 0; i < n; i++) sorted[i] = v[i * 5 + 3];
        Arrays.sort(sorted);
        float low = sorted[(int) ((n - 1) * 0.02)], high = sorted[(int) ((n - 1) * 0.98)];
        float least = Here.span(device.isEmpty() ? layer : Signals.WIFI);
        real = null;
        if (high - low < least) { // nearly the same everywhere, so the colours should look nearly the same
            real = new float[]{low, high};
            float mid = (low + high) / 2;
            low = mid - least / 2;
            high = mid + least / 2;
        }
        paint.setStyle(Paint.Style.FILL);
        lean();
        c.save();
        c.concat(flat);
        float most = 0;
        for (int i = 0; i < v.length; i += 5) most = Math.max(most, v[i + 4]);
        int[] ramp = ramp();
        double turned = device.isEmpty() ? picture.room.along : 0, co = Math.cos(turned), si = Math.sin(turned);
        c.rotate((float) Math.toDegrees(turned)); // square to the walls
        for (int i = 0; i < v.length; i += 5) {
            double up = (v[i + 2] - 1.1 - cz) * cosT / sinT; // higher looks further away
            double wx = v[i] + up * sinY, wy = v[i + 1] + up * cosY;
            float x = (float) (wx * co + wy * si), y = (float) (wy * co - wx * si);
            boolean once = v[i + 4] < 1.5f / Mapper.SURE && most > 1.5f / Mapper.SURE; // paler where nothing has backed it up yet
            paint.setColor(Look.ramp(ramp, (v[i + 3] - low) / Math.max(1e-6f, high - low)) & 0xFFFFFF | (once ? 105 : (int) (130 + 115 * v[i + 4])) << 24);
            paint.setStyle(Paint.Style.FILL);
            c.drawRect(x - half, y - half, x + half, y + half, paint);
        }
        paint.setAntiAlias(true);
        c.restore();
        return new float[]{low, high};
    }

    private void trail(Canvas c) {
        float[] p = picture.path;
        if (p.length < 6) return;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Look.dp(getContext(), 1.2f));
        paint.setColor(0x40E9E1F7);
        path.rewind();
        path.moveTo(sx(p[0], p[1]), sy(p[0], p[1], p[2]));
        for (int i = 3; i < p.length; i += 3) {
            float x = sx(p[i], p[i + 1]), y = sy(p[i], p[i + 1], p[i + 2]);
            if (i / 3 < picture.leapt.length && picture.leapt[i / 3]) path.moveTo(x, y); else path.lineTo(x, y);
        }
        c.drawPath(path, paint);
    }

    /** The room: what the camera saw in dull purple, and what answered the chirps brighter on top. */
    private void dots(Canvas c, float[] v, int low, int high, double size, float from, float to) {
        if (v.length == 0) return;
        Arrays.fill(filled, 0);
        float base = picture.path.length > 2 ? picture.path[2] : 0;
        for (int i = 0; i < v.length; i += 4) {
            float over = v[i + 2] - base;
            over -= Math.floor((over + 0.3f) / 2.8f) * 2.8f; // height above the nearest floor
            if (over < from || over >= to) continue;
            if (over > 1.9f && tilt > 0.6) continue; // looking down, the ceiling would hide the rooms
            int shade = Math.max(0, Math.min(SHADES - 1, (int) ((over + 0.1f) / 2.6f * SHADES)));
            int b = shade * SOLIDS + Math.min(SOLIDS - 1, (int) (v[i + 3] * SOLIDS));
            if (filled[b] + 2 > batch[b].length) batch[b] = Arrays.copyOf(batch[b], batch[b].length * 2);
            batch[b][filled[b]++] = sx(v[i], v[i + 1]);
            batch[b][filled[b]++] = sy(v[i], v[i + 1], v[i + 2]);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth((float) Math.max(3, scale * size));
        for (int b = 0; b < batch.length; b++) {
            if (filled[b] == 0) continue;
            int color = Look.mix(low, high, b / SOLIDS / (float) (SHADES - 1));
            paint.setColor(color & 0xFFFFFF | (50 + 50 * (b % SOLIDS)) << 24);
            c.drawPoints(batch[b], 0, filled[b], paint);
        }
        paint.setStrokeCap(Paint.Cap.BUTT);
    }

    private void label(Canvas c, float x, float y, String text, int color) {
        float w = words.measureText(text), pad = Look.dp(getContext(), 6), up = Look.dp(getContext(), 26);
        x = Math.max(w / 2 + pad, Math.min(getWidth() - w / 2 - pad, x));
        y = Math.max(up + words.getTextSize() + pad, Math.min(getHeight() - Look.dp(getContext(), 44), y)); // never off the screen
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xE60B0714);
        c.drawRoundRect(x - w / 2 - pad, y - up - words.getTextSize() - pad / 2, x + w / 2 + pad, y - up + pad, pad, pad, paint);
        paint.setColor(color);
        c.drawRect(x - 1.5f, y - up + pad, x + 1.5f, y, paint);
        words.setColor(color);
        words.setTextAlign(Paint.Align.CENTER);
        c.drawText(text, x, y - up, words);
    }

    private void pins(float[] v, float[] ends, Mapper.Device chosen) {
        if (pinned != v && chosen == null || chosen != null) pins = Signals.ends(Signals.smooth(v), layer.equals(Signals.ALL) && chosen == null ? 0.05 : Here.span(chosen != null ? Signals.WIFI : layer) / 2);
        pinned = v;
        int[] at = pins;
        if (at == null) return;
        String[] names = chosen != null ? new String[]{"Weakest", "Strongest"}
                : layer.equals(Mapper.MAGNETIC) ? new String[]{"Lowest", "Highest"}
                : layer.equals(Mapper.SOUND) || layer.equals(Mapper.HIGH) ? new String[]{"Quietest", "Loudest"}
                : layer.equals(Mapper.LIGHT) ? new String[]{"Darkest", "Brightest"}
                : layer.equals(Mapper.HUM) ? new String[]{"Least", "Most"} : new String[]{"Quietest", "Busiest"};
        for (int i = 0; i < (chosen != null && chosen.place != null ? 1 : 2); i++) { // the ring already marks the strong end
            float x = v[at[i]], y = v[at[i] + 1], z = v[at[i] + 2] - 1.1f;
            tag(sx(x, y), sy(x, y, z), names[i], i == 0 ? 0xFFB7A6FF : 0xFFFBE58A, i == 0 ? 3 : 2);
        }
    }

    private void ring(Canvas c, Mapper.Device d) {
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Look.dp(getContext(), 2));
        paint.setColor(Look.PALE);
        path.rewind();
        double r = d.place[2], z = d.height - 1.1;
        for (int i = 0; i <= 40; i++) {
            double x = d.place[0] + r * Math.cos(i * Math.PI / 20), y = d.place[1] + r * Math.sin(i * Math.PI / 20);
            if (i == 0) path.moveTo(sx(x, y), sy(x, y, z)); else path.lineTo(sx(x, y), sy(x, y, z));
        }
        c.drawPath(path, paint);
        tag(sx(d.place[0], d.place[1]), sy(d.place[0], d.place[1], z), "About here, within " + Math.max(2, Math.round(r * 3.281)) + " ft", Look.PALE, 0);
    }

    private void phone(Canvas c) {
        float[] m = picture.me;
        float x = sx(m[0], m[1]), y = sy(m[0], m[1], m[2]);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Look.dp(getContext(), 3));
        paint.setColor(0xFFFBE58A);
        c.drawLine(x, y, sx(m[0] + m[3] * 0.9, m[1] + m[4] * 0.9), sy(m[0] + m[3] * 0.9, m[1] + m[4] * 0.9, m[2] + m[5] * 0.9), paint);
        paint.setStyle(Paint.Style.FILL);
        c.drawCircle(x, y, Look.dp(getContext(), 6), paint);
    }

    private void legend(Canvas c, float[] ends) {
        boolean taps = false, changed = false;
        for (Pile p : piles) { taps |= p.taps > 0; changed |= !p.changes.isEmpty(); }
        float pad = Look.dp(getContext(), 12), wide = Look.dp(getContext(), 120), tall = Look.dp(getContext(), 8), y = getHeight() - pad - tall;
        if (ends == null) { // nothing to colour, and the dots still have to say what they are
            float line = y + tall;
            if (changed) line = note(c, pad, line, 0xFF3FD9C0, "something changed");
            if (taps) line = note(c, pad, line, 0xFFFFC94A, "you tapped a wall");
            if (changed || taps) key.set(0, line, pad * 2 + wide, getHeight());
            return;
        }
        int[] ramp = ramp();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFF000000);
        paint.setShader(new LinearGradient(pad, 0, pad + wide, 0, ramp, null, Shader.TileMode.CLAMP));
        c.drawRoundRect(pad, y, pad + wide, y + tall, tall / 2, tall / 2, paint);
        paint.setShader(null);
        String unit = !device.isEmpty() ? " dBm" : layer.equals(Mapper.MAGNETIC) || layer.equals(Mapper.HUM) ? " µT"
                : layer.equals(Mapper.SOUND) || layer.equals(Mapper.HIGH) ? " dB" : layer.equals(Mapper.LIGHT) ? " lux" : " dBm";
        boolean order = device.isEmpty() && layer.equals(Signals.ALL);
        String form = layer.equals(Mapper.HUM) && device.isEmpty() ? "%.1f" : "%.0f";
        words.setColor(Look.DIM);
        words.setTextAlign(Paint.Align.LEFT);
        String low = order ? "Quiet" : String.format(Locale.US, form, ends[0]), high = order ? "Busy" : String.format(Locale.US, form, ends[1]) + unit;
        c.drawText(low, pad, y - Look.dp(getContext(), 6), words);
        float top = y - Look.dp(getContext(), 24) - words.getTextSize();
        // what the dots mean, and that a flat looking map really is flat
        float line = top;
        if (real != null) line = note(c, pad, line, 0, "Nearly even: " + String.format(Locale.US, form, real[1] - real[0]) + unit.replace("dBm", "dB") + " apart");
        if (changed) line = note(c, pad, line, 0xFF3FD9C0, "something changed");
        if (taps) line = note(c, pad, line, 0xFFFFC94A, "you tapped a wall");
        key.set(0, line, pad * 2 + Math.max(wide, words.measureText(name)), getHeight());
        words.setColor(Look.PALE);
        c.drawText(name, pad, y - Look.dp(getContext(), 24), words);
        words.setColor(Look.DIM);
        words.setTextAlign(Paint.Align.RIGHT);
        c.drawText(high, pad + wide, y - Look.dp(getContext(), 6), words);
    }

    /** A line above the legend, with its dot; gives back where the next one goes. */
    private float note(Canvas c, float x, float y, int dot, String text) {
        float tall = words.getTextSize();
        if (dot != 0) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(dot);
            c.drawCircle(x + tall / 3, y - tall / 3, tall / 3.5f, paint);
        }
        words.setTextAlign(Paint.Align.LEFT);
        words.setColor(Look.DIM);
        c.drawText(text, dot == 0 ? x : x + tall, y, words);
        return y - tall * 1.3f;
    }
}
