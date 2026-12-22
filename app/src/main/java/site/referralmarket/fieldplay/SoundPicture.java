package site.referralmarket.fieldplay;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.View;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/** Sound as a picture: time runs left to right, low pitches at the bottom, brighter is louder. */
final class SoundPicture extends View {
    private static final int WIDE = 320, HIGH = 220;
    private static final int[] MARKS = {500, 2000, 5000, 10000, 16000};
    private static final String[] NAMES = {"500 Hz", "2,000", "5,000", "10,000", "16,000"};

    private final Bitmap picture;
    private final int columns; // how much of the picture is one clip; the live one scrolls instead
    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG), line = new Paint(), words = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int next;
    private double loudest;
    private long loudestAt;

    SoundPicture(Context context) { this(context, Bitmap.createBitmap(WIDE, HIGH, Bitmap.Config.ARGB_8888), false); }

    private SoundPicture(Context context, Bitmap picture, boolean still) {
        super(context);
        this.picture = picture;
        columns = still ? picture.getWidth() : 0;
        if (!still) picture.eraseColor(color(0));
        line.setColor(0x40F4ECD8);
        words.setColor(0xB0F4ECD8);
        words.setTextSize(Look.dp(context, 10));
    }

    /** Dark teal for quiet, through gold, to cream for loud. */
    private static int color(float db) {
        float f = Math.max(0, Math.min(1, (db - 6) / 50));
        int[] a = f < 0.5f ? new int[]{6, 32, 34} : new int[]{217, 182, 111};
        int[] b = f < 0.5f ? new int[]{217, 182, 111} : new int[]{255, 250, 235};
        float t = f < 0.5f ? f * 2 : f * 2 - 1;
        int c = 0xFF;
        for (int i = 0; i < 3; i++) c = c << 8 | Math.round(a[i] + (b[i] - a[i]) * t);
        return c;
    }

    /** Low pitches get more room than an even scale would give them. */
    private static double height(double hertz) { return Math.sqrt(hertz / (Fft.RATE / 2.0)); }

    private static void paintColumn(Bitmap picture, int x, float[] loudness) {
        int[] column = new int[HIGH];
        for (int y = 0; y < HIGH; y++) {
            double low = (double) (HIGH - 1 - y) / HIGH, high = (double) (HIGH - y) / HIGH;
            int from = (int) (low * low * loudness.length), to = Math.max(from + 1, (int) (high * high * loudness.length));
            float most = 0;
            for (int i = from; i < Math.min(to, loudness.length); i++) most = Math.max(most, loudness[i]);
            column[y] = color(most);
        }
        picture.setPixels(column, 0, 1, x, 0, 1, HIGH);
    }

    void add(float[] loudness) {
        paintColumn(picture, next, loudness);
        next = (next + 1) % WIDE;
        double now = Fft.loudest(loudness);
        if (now > 0) { loudest = now; loudestAt = System.currentTimeMillis(); }
        invalidate();
    }

    /** The standout pitch of the last second, or 0. */
    double loudest() { return System.currentTimeMillis() - loudestAt < 1000 ? loudest : 0; }

    /** The picture of a saved clip, or null if it cannot be read. */
    static SoundPicture of(Context context, File wav) {
        byte[] bytes = new byte[(int) wav.length()];
        try (DataInputStream in = new DataInputStream(new FileInputStream(wav))) {
            in.readFully(bytes);
        } catch (IOException e) {
            return null;
        }
        short[] samples = new short[Math.max(0, bytes.length - 44) / 2];
        for (int i = 0; i < samples.length; i++) samples[i] = (short) (bytes[44 + i * 2] & 255 | bytes[45 + i * 2] << 8);
        int hop = Fft.SIZE / 2, count = (samples.length - Fft.SIZE) / hop;
        if (count < 2) return null;
        Bitmap picture = Bitmap.createBitmap(count, HIGH, Bitmap.Config.ARGB_8888);
        for (int x = 0; x < count; x++) paintColumn(picture, x, Fft.loudness(samples, x * hop));
        return new SoundPicture(context, picture, true);
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (columns > 0) {
            canvas.drawBitmap(picture, null, new Rect(0, 0, w, h), paint);
        } else { // oldest on the left
            int split = Math.round((WIDE - next) / (float) WIDE * w);
            canvas.drawBitmap(picture, new Rect(next, 0, WIDE, HIGH), new Rect(0, 0, split, h), paint);
            if (next > 0) canvas.drawBitmap(picture, new Rect(0, 0, next, HIGH), new Rect(split, 0, w, h), paint);
        }
        if (columns > 0) { // a clip is shorter than the graphs under it, so it carries its own times
            float all = Clips.SECONDS_BEFORE + Clips.SECONDS_AFTER, x = Clips.SECONDS_BEFORE / all * w;
            line.setColor(Look.RED);
            canvas.drawRect(x, 0, x + Look.dp(getContext(), 1), h, line);
            line.setColor(0x40F4ECD8);
            String after = "+" + Clips.SECONDS_AFTER + " s";
            float y = h - Look.dp(getContext(), 5), side = Look.dp(getContext(), 6);
            canvas.drawText(after, w - words.measureText(after) - side, y, words);
            canvas.drawText("-" + Clips.SECONDS_BEFORE + " s", x - words.measureText("-1.5 s") - side, y, words);
        }
        for (int i = 0; i < MARKS.length; i++) {
            float y = (float) (h - height(MARKS[i]) * h);
            canvas.drawLine(0, y, w, y, line);
            canvas.drawText(NAMES[i], Look.dp(getContext(), 6), y - 3, words);
        }
    }
}
