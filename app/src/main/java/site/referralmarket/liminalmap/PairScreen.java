package site.referralmarket.liminalmap;

import site.referralmarket.fieldplay.R;
import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Insets;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.util.List;
import java.util.Locale;

import site.referralmarket.fieldplay.Turns;

/** Links two phones: each is told its part, they find each other, chirp until they have, and say so. */
public class PairScreen extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView state, more;
    private Button first, second;
    private Picture picture;
    private Switch swap;
    private Button test;
    private Turns turns;
    private boolean shownResults;
    private boolean stays; // the part being asked for, until the link exists
    private long linkedAt, readyAt, brightUntil;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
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
        int side = Look.dp(this, 20);
        TextView head = Look.text(this, "Sync another device", 22, Look.PALE);
        head.setPadding(side, side, side, 0);
        page.addView(head);
        picture = new Picture(this);
        picture.setContentDescription("Picture of the two phones");
        page.addView(picture, new LinearLayout.LayoutParams(-1, 0, 1));
        state = Look.text(this, "", 24, Look.PALE);
        state.setGravity(Gravity.CENTER);
        state.setPadding(side, 0, side, Look.dp(this, 8));
        page.addView(state);
        more = Look.text(this, "", 16, Look.DIM);
        more.setGravity(Gravity.CENTER);
        more.setMinLines(3);
        more.setPadding(side, 0, side, side);
        page.addView(more);
        swap = new Switch(this);
        swap.setText("Swap recordings and maps");
        swap.setTextColor(Look.PALE);
        swap.setTextSize(16);
        swap.setPadding(side, 0, side, Look.dp(this, 14));
        swap.setOnClickListener(v -> { if (Pairing.current != null) Pairing.current.swapping(swap.isChecked()); });
        page.addView(swap, new LinearLayout.LayoutParams(-1, -2));
        first = Look.button(this, "", true);
        test = Look.button(this, "", false);
        second = Look.button(this, "", false);
        for (Button b : new Button[]{first, test, second}) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.setMargins(side, 0, side, Look.dp(this, 10));
            page.addView(b, p);
        }
        test.setOnClickListener(v -> {
            if (turns == null) return;
            if (turns.running()) turns.stop();
            else { shownResults = false; turns.start(); }
            paint();
        });
        first.setOnClickListener(v -> {
            Pairing now = Pairing.current;
            if (turns != null && now != null) turns.stop();
            if (now == null) choose(false);
            else if (!now.stays && now.ready) { startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP)); finish(); }
        });
        second.setOnClickListener(v -> {
            if (Pairing.current == null) choose(true);
            else { Pairing.end(); paint(); }
        });
        setContentView(page);
        paint();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            paint();
            handler.postDelayed(this, 250);
        }
    };

    @Override protected void onResume() { super.onResume(); tick.run(); }

    @Override protected void onPause() { handler.removeCallbacks(tick); super.onPause(); }

    @Override protected void onStop() {
        Pairing now = Pairing.current;
        if (turns != null) turns.close();
        // the one that stays can only hear while it is on screen; a half-made link isn't left chirping
        if (now != null && (now.stays || !now.ready) && !isChangingConfigurations()) Pairing.end();
        super.onStop();
    }

    private void choose(boolean asStays) {
        stays = asStays;
        if (Session.current != null && Session.current.walking) { say("Stop the walk first", "Link the phones, then start walking."); return; }
        String[] wanted = stays
                ? Build.VERSION.SDK_INT >= 31 ? new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE}
                : new String[]{Manifest.permission.RECORD_AUDIO}
                : Build.VERSION.SDK_INT >= 31 ? new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}
                : new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.ACCESS_FINE_LOCATION};
        needed = wanted;
        List<String> missing = Phone.missing(this, wanted);
        // Wi-Fi distance is an extra: asked for along with the rest, but linking goes ahead without it
        if (WifiRange.able(this)) for (String p : Phone.missing(this, WifiRange.wanted())) if (!missing.contains(p)) missing.add(p);
        if (!missing.isEmpty()) requestPermissions(missing.toArray(new String[0]), 1);
        else bluetooth();
    }

    private String[] needed = {};

    @Override public void onRequestPermissionsResult(int code, String[] what, int[] how) {
        if (how.length > 0 && Phone.missing(this, needed).isEmpty()) bluetooth();
        else say("Not allowed yet", "Linking needs the microphone and nearby devices" + (stays ? "." : ", and location so Android will let it look for the other phone."));
    }

    @SuppressLint("MissingPermission") // asked for just before
    private void bluetooth() {
        BluetoothManager manager = getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null) { say("No Bluetooth here", "This needs a phone with Bluetooth."); return; }
        try {
            if (!adapter.isEnabled()) { startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), 2); return; }
        } catch (SecurityException | android.content.ActivityNotFoundException e) {
            say("Bluetooth is off", "Turn it on, then try again.");
            return;
        }
        LocationManager places = getSystemService(LocationManager.class);
        if (!stays && Build.VERSION.SDK_INT >= 28 && places != null && !places.isLocationEnabled()) {
            say("Location is off", "Android needs it on to look for the other phone. Turn it on, then try again.");
            return;
        }
        Pairing.begin(this, stays);
        linkedAt = 0;
        paint();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request != 2) return;
        if (result == RESULT_OK) bluetooth();
        else say("Bluetooth is off", "The two phones talk over it.");
    }

    private String said, saidMore;
    private long saidUntil;

    /** Something that stopped it, shown for a while. */
    private void say(String big, String small) {
        said = big;
        saidMore = small;
        saidUntil = SystemClock.elapsedRealtime() + 20000;
        paint();
    }

    private static void size(TextView v, int sp) {
        if (Math.round(v.getTextSize() / v.getResources().getDisplayMetrics().scaledDensity) != sp) v.setTextSize(sp);
    }

    /** A touch anywhere lights a dimmed screen up again. */
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        brightUntil = SystemClock.elapsedRealtime() + 15000;
        return super.dispatchTouchEvent(e);
    }

    private static void set(TextView v, String text) {
        if (!v.getText().toString().equals(text)) v.setText(text);
    }

    private void paint() {
        Pairing p = Pairing.current;
        String big, small, one, two;
        if (p == null) {
            boolean stopped = said != null && SystemClock.elapsedRealtime() < saidUntil;
            big = stopped ? said : "Two phones";
            small = stopped ? saidMore : "Open this on both. One walks with you, the other stays in one spot, and the map learns how far you are from it.";
            one = "I walk with this one";
            two = "This one stays put";
            picture.show(0, false);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            dim(false);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (p.linked && linkedAt == 0) linkedAt = SystemClock.elapsedRealtime();
            if (!p.linked) linkedAt = 0;
            double d = p.distance();
            String apart = Double.isNaN(d) ? "" : String.format(Locale.US, "%.0f ft apart. ", d * 3.281);
            if (!p.trouble.isEmpty()) { big = p.trouble; small = "Stop, fix that, and try again."; }
            else if (p.ready) {
                big = p.stays ? "Leave me here" : "Ready";
                small = p.stays ? apart + "Keep this screen on."
                        : apart + (!p.linked ? "The link dropped. It is looking again."
                        : (p.wifiOnly ? "By Wi-Fi only, no chirps heard yet, so this is rough. " : "") + "Leave the other phone where it is, then walk.");
            } else if (!p.linked) {
                big = "Looking for the other phone";
                small = "On the other one, open this and pick " + (p.stays ? "\"I walk with this one\"." : "\"This one stays put\".");
            } else {
                big = "Listening for each other";
                small = SystemClock.elapsedRealtime() - linkedAt > 20000
                        ? "Not hearing it yet. Uncover the bottom of both phones, turn the sound up, and keep them in the same room."
                        : "You'll hear them chirp. Keep them in the same room, a few feet apart.";
            }
            boolean walk = !p.stays && p.ready;
            one = walk ? "Open the map" : null;
            two = p.stays || p.ready ? "Stop linking" : "Cancel";
            if (p.ready && !p.swapSays().isEmpty()) small += "\n" + p.swapSays() + ".";
            picture.show(p.ready ? 3 : p.linked ? 2 : 1, p.stays);
        }
        swap.setVisibility(p != null && p.ready && Exchange.able() ? View.VISIBLE : View.GONE);
        if (p != null && p.ready && p.linked) {
            if (turns == null) turns = new Turns(this, !p.stays, line -> {
                Pairing now = Pairing.current;
                if (now != null) now.sendLine(line);
            }, () -> Pairing.current == null ? Double.NaN : Pairing.current.distance());
            Turns mine = turns;
            p.turns = mine::heard;
        }
        boolean testing = turns != null && turns.running();
        if (testing) small = turns.say();
        test.setVisibility(p != null && p.ready && !p.stays && turns != null && (p.linked || testing) ? View.VISIBLE : View.GONE);
        set(test, testing ? "Stop testing" : "Take turns testing");
        if (turns != null && turns.done() && !shownResults && !turns.running()) {
            shownResults = true;
            Turns mine = turns;
            handler.postDelayed(() -> { // the last lines from the other phone are still on their way
                if (!isFinishing() && !isDestroyed()) new AlertDialog.Builder(this).setTitle(R.string.s_taking_turns)
                        .setMessage(mine.say()).setPositiveButton(R.string.s_ok, null).show();
            }, 2000);
        }
        if (p != null) swap.setChecked(Exchange.on(this));
        // the one left behind says it large enough to read without picking it up, and stays bright for a while
        boolean left = p != null && p.stays && p.ready;
        long now = SystemClock.elapsedRealtime();
        if (!left) readyAt = 0;
        else if (readyAt == 0) readyAt = now;
        dim(left && now - readyAt > 30000 && now > brightUntil);
        size(state, left ? 44 : 24);
        size(more, left ? 24 : 16);
        set(state, big);
        set(more, small);
        first.setVisibility(one == null ? View.GONE : View.VISIBLE);
        if (one != null) set(first, one);
        set(second, two);
    }

    /** The one left behind doesn't need to light the room. */
    private void dim(boolean on) {
        WindowManager.LayoutParams a = getWindow().getAttributes();
        float want = on ? 0.08f : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        if (a.screenBrightness == want) return;
        a.screenBrightness = want;
        getWindow().setAttributes(a);
    }

    /** Two phones and what passes between them: nothing yet, looking, chirping at each other, or linked. */
    private static final class Picture extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private int stage;
        private boolean stays;

        Picture(Context c) { super(c); }

        void show(int stage, boolean stays) {
            if (stage == this.stage && stays == this.stays) return;
            this.stage = stage;
            this.stays = stays;
            setContentDescription(new String[]{"Two phones, not linked", "Looking for the other phone", "Two phones chirping", "Two phones linked"}[stage]);
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), tall = Math.min(h * 0.5f, w * 0.38f), wide = tall * 0.5f, y = h / 2;
            float left = w * 0.18f, right = w * 0.82f;
            float t = SystemClock.uptimeMillis() % 1600 / 1600f;
            phone(c, stays ? right : left, y, wide, tall, true);
            phone(c, stays ? left : right, y, wide, tall, stage >= 2);
            float from = left + wide / 2, to = right - wide / 2;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeWidth(Look.dp(getContext(), 3));
            if (stage == 1) rings(c, stays ? to : from, y, tall, stays ? 180 : 0, t);
            if (stage == 2) { // each in turn
                if (t < 0.5f) rings(c, from, y, tall, 0, t * 2);
                else rings(c, to, y, tall, 180, t * 2 - 1);
            }
            if (stage == 3) {
                paint.setColor(0xFF9BF1FF);
                c.drawLine(from + wide * 0.2f, y, to - wide * 0.2f, y, paint);
                float m = (from + to) / 2, s = wide * 0.35f;
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(Look.NIGHT);
                c.drawCircle(m, y, s, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(0xFF9BF1FF);
                c.drawCircle(m, y, s, paint);
                path.rewind();
                path.moveTo(m - s * 0.45f, y);
                path.lineTo(m - s * 0.1f, y + s * 0.35f);
                path.lineTo(m + s * 0.5f, y - s * 0.35f);
                c.drawPath(path, paint);
            }
            if (stage == 1 || stage == 2) postInvalidateDelayed(40);
        }

        private void phone(Canvas c, float x, float y, float wide, float tall, boolean lit) {
            float r = wide * 0.18f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(lit ? Look.CARD : Look.NIGHT);
            c.drawRoundRect(x - wide / 2, y - tall / 2, x + wide / 2, y + tall / 2, r, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Look.dp(getContext(), 2));
            paint.setColor(lit ? 0xFFCDBBF7 : 0xFF5B4A7A);
            c.drawRoundRect(x - wide / 2, y - tall / 2, x + wide / 2, y + tall / 2, r, r, paint);
            c.drawLine(x - wide * 0.14f, y - tall / 2 + r, x + wide * 0.14f, y - tall / 2 + r, paint);
        }

        private void rings(Canvas c, float x, float y, float tall, float toward, float t) {
            for (int i = 0; i < 3; i++) {
                float at = (t + i / 3f) % 1, r = tall * (0.12f + 0.6f * at);
                paint.setColor(0xFFCDBBF7);
                paint.setAlpha(Math.round(230 * (1 - at)));
                c.drawArc(x - r, y - r, x + r, y + r, toward - 40, 80, false, paint);
            }
            paint.setAlpha(255);
        }
    }
}
