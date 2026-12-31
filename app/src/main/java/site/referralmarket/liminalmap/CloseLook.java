package site.referralmarket.liminalmap;

import site.referralmarket.fieldplay.R;
import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.Paint;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Points the phone at one thing and reads how far everything in that direction is. */
public class CloseLook extends Activity implements SensorEventListener {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView head, list;
    private Button hold, pitch;
    private Chart chart;
    private Ears ears;
    private Probe probe;
    private boolean silent, held, deaf;
    private volatile boolean moved;
    private long still;
    private List<Probe.Echo> echoes = new ArrayList<>();
    private float[] loud = {};

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        silent = getSharedPreferences("settings", MODE_PRIVATE).getBoolean("silent look", false);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Look.NIGHT);
        page.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });
        int side = Look.dp(this, 16);
        head = Look.text(this, "", 22, Look.PALE);
        head.setPadding(side, side, side, Look.dp(this, 6));
        head.setMinLines(2);
        list = Look.text(this, "", 16, Look.DIM);
        list.setPadding(side, 0, side, side);
        list.setLineSpacing(Look.dp(this, 4), 1);
        chart = new Chart(this);
        chart.setContentDescription("Chart of what was heard");
        page.addView(head);
        page.addView(chart, new LinearLayout.LayoutParams(-1, 0, 2));
        page.addView(list, new LinearLayout.LayoutParams(-1, 0, 3));
        LinearLayout row = new LinearLayout(this);
        hold = Look.button(this, getString(R.string.s_keep_this), true);
        hold.setOnClickListener(v -> { held = !held; if (held) rest(); else begin(); paint(); });
        pitch = Look.button(this, "", false);
        pitch.setOnClickListener(v -> {
            silent = !silent;
            getSharedPreferences("settings", MODE_PRIVATE).edit().putBoolean("silent look", silent).apply();
            held = false;
            rest();
            begin();
            paint();
        });
        row.addView(hold, Look.cell(this, 1));
        row.addView(pitch, Look.cell(this, 1));
        page.addView(row);
        setContentView(page);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (!Phone.granted(this, Manifest.permission.RECORD_AUDIO)) requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 1);
        paint();
    }

    @Override public void onRequestPermissionsResult(int code, String[] what, int[] how) {
        if (Phone.granted(this, Manifest.permission.RECORD_AUDIO) && !held) { rest(); begin(); }
        paint();
    }

    @Override protected void onResume() { super.onResume(); if (!held) begin(); }

    @Override protected void onPause() {
        keep(); // so that it goes along with everything else that gets shared
        rest();
        super.onPause();
    }

    private void keep() {
        if (echoes.isEmpty()) return;
        try (OutputStream out = openFileOutput("closelook.txt", MODE_PRIVATE)) { out.write(report().getBytes(StandardCharsets.UTF_8)); }
        catch (IOException ignored) { }
    }

    private void begin() {
        if (ears != null || !Phone.granted(this, Manifest.permission.RECORD_AUDIO)) return;
        deaf = false;
        echoes = new ArrayList<>();
        loud = new float[0];
        Probe mine = probe = new Probe(silent ? Chirp.silent() : Chirp.wide());
        ears = new Ears(this, silent, (near, far) -> {
            if (moved) { mine.forget(); moved = false; }
            boolean heard = mine.add(near, far);
            List<Probe.Echo> now = heard ? mine.echoes() : new ArrayList<>();
            float[] curve = new float[heard ? mine.loud.length : 0];
            for (int i = 0; i < curve.length; i++) curve[i] = (float) mine.loud[i];
            handler.post(() -> { if (probe != mine || held) return; deaf = !heard; echoes = now; loud = curve; paint(); });
        }, new Ears.Listener() {
            @Override public void ping(long ms, double quiet, double high, byte[] profile) { }
            @Override public void deaf(boolean is) { handler.post(() -> { if (probe == mine && is && !held) { deaf = true; paint(); } }); }
        });
        ears.start();
        SensorManager sensors = getSystemService(SensorManager.class);
        Sensor turn = sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
        if (turn != null) sensors.registerListener(this, turn, 20000);
    }

    private void rest() {
        if (ears != null) ears.stop();
        ears = null;
        getSystemService(SensorManager.class).unregisterListener(this);
    }

    @Override public void onSensorChanged(SensorEvent e) {
        double turning = Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]);
        if (turning > 0.35) { moved = true; still = 0; } // pointing at something else now
        else if (still == 0) still = System.currentTimeMillis();
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }

    private static String far(double metres) {
        int inches = (int) Math.round(metres * 39.37);
        return inches < 24 ? inches + " in" : inches / 12 + " ft" + (inches % 12 == 0 ? "" : " " + inches % 12 + " in");
    }

    private static String say(Probe.Echo e) {
        String s = far(e.metres) + "   ";
        s += Double.isNaN(e.facing) ? "" : e.facing > 0.55 ? "ahead" : e.facing < -0.55 ? "behind the phone" : "off to the side";
        if (e.again) s += (s.endsWith(" ") ? "" : ", ") + "or the first one bouncing twice";
        return s;
    }

    private float[] drawn;

    /** Only when it changes, so the screen can come to rest and a screen reader can keep up. */
    private static void say(TextView v, String s) { if (!s.contentEquals(v.getText())) v.setText(s); }

    private void paint() {
        say(hold, held ? "Look again" : "Keep this");
        say(pitch, silent ? "Silent" : "Sharp");
        String about = silent ? "Silent chirps. Press for sharper ones you can hear" : "Sharp ticks. Press for silent ones";
        if (!about.contentEquals(pitch.getContentDescription() == null ? "" : pitch.getContentDescription())) pitch.setContentDescription(about);
        Probe.Echo last = null, first = null;
        StringBuilder b = new StringBuilder();
        for (Probe.Echo e : echoes) {
            b.append(b.length() == 0 ? "" : "\n").append(say(e));
            if (!e.ahead() || e.again) continue;
            if (first == null) first = e;
            last = e;
        }
        String h;
        if (!Phone.granted(this, Manifest.permission.RECORD_AUDIO)) h = "This needs the microphone";
        else if (deaf) h = "Can't hear its own chirps. Is something covering the bottom edge?";
        else if (last == null) h = "Point the charging port at it and hold still";
        else if (last == first) h = "Something " + far(first.metres) + " ahead";
        else h = "Goes back " + far(last.metres) + ", with something at " + far(first.metres);
        say(head, h);
        say(list, b.toString());
        if (drawn != loud && (drawn == null || drawn.length + loud.length > 0)) chart.invalidate();
        drawn = loud;
    }

    /** Distances and the curve they came from. No sound. */
    private String report() {
        StringBuilder b = new StringBuilder("Omitter close look, ").append(silent ? "silent" : "sharp").append(", ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        for (Probe.Echo e : echoes) b.append(String.format(Locale.US, "%.3f m, %.0f dB, %.2f%s\n", e.metres, e.clear, e.facing, e.again ? ", twice another" : ""));
        if (ears != null) b.append(ears.about).append('\n');
        for (float v : loud) b.append(Math.round(v)).append(' ');
        return b.toString();
    }

    /** Loudness against distance, with the things it stands for marked. */
    private final class Chart extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Chart(Context c) { super(c); setContentDescription("Echoes by distance"); }

        @Override protected void onDraw(Canvas c) {
            float pad = Look.dp(getContext(), 16), w = getWidth() - 2 * pad, h = getHeight() - Look.dp(getContext(), 24);
            double far = 1.5; // metres shown: enough for the furthest thing ahead
            for (Probe.Echo e : echoes) if (e.ahead()) far = Math.max(far, Math.min(5, e.metres * 1.25));
            paint.setTextSize(Look.dp(getContext(), 12));
            paint.setTextAlign(Paint.Align.CENTER);
            for (int ft = 0; ft / 3.281 <= far; ft += far > 3 ? 2 : 1) {
                float x = pad + (float) (ft / 3.281 / far) * w;
                paint.setColor(0x24A99BC4);
                c.drawLine(x, 0, x, h, paint);
                paint.setColor(Look.DIM);
                c.drawText(ft + " ft", x, getHeight() - Look.dp(getContext(), 6), paint);
            }
            paint.setStrokeWidth(Look.dp(getContext(), 1.5f));
            paint.setColor(0xFF6A53B0);
            float px = 0, py = 0;
            for (int i = 40; i < loud.length && Probe.metres(i) <= far; i++) {
                float x = pad + (float) (Probe.metres(i) / far) * w, y = high(loud[i], h);
                if (i > 40) c.drawLine(px, py, x, y, paint);
                px = x; py = y;
            }
            for (Probe.Echo e : echoes) {
                if (e.metres > far) continue;
                float x = pad + (float) (e.metres / far) * w, y = high((float) e.clear, h);
                paint.setColor(e.ahead() && !e.again ? 0xFFFBE58A : Look.DIM);
                c.drawLine(x, y, x, h, paint);
                c.drawCircle(x, y, Look.dp(getContext(), 5), paint);
            }
        }

        private float high(float db, float h) { return h - Math.max(0, Math.min(1, db / 50)) * h * 0.9f; }
    }
}
