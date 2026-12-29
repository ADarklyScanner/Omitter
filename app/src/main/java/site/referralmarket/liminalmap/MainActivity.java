package site.referralmarket.liminalmap;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Insets;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.util.SparseBooleanArray;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.ar.core.ArCoreApk;
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException;
import com.google.ar.core.exceptions.UnavailableException;

import site.referralmarket.fieldplay.Saved;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {
    private static final String[] WANTED = {Manifest.permission.RECORD_AUDIO, Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.POST_NOTIFICATIONS};
    private static final String[] LAYERS = {Mapper.MAGNETIC, Mapper.HUM, Mapper.SOUND, Mapper.HIGH,
            Mapper.LIGHT, Signals.ALL, Signals.WIFI, Signals.BLUETOOTH, Signals.CELL};
    private static final String[] CALLED = {"Magnetic", "Hum", "Sound", "Too high to hear", "Light", "All signals", "Wi-Fi", "Bluetooth", "Cell", "One device"};
    private static final int[] ORDER = {0, 1, 2, 3, 4, 6, 7, 8, 5, 9}; // one thing at a time first, the mix after them
    private MapView other; // the second half of a side by side look
    private String beside = ""; // the layer in it, "" when there is only the one view
    private boolean folded; // the live readings card, tucked down to one line
    private static File showing, adding; // the saved map on screen, and the one a walk is being added to
    private static String example = "example.map"; // which made up place stands in when no saved map is on screen

    private final Handler handler = new Handler(Looper.getMainLooper());
    private SharedPreferences saved;
    private MapView map;
    private TextView title, status;
    private final TextView[] now = new TextView[2]; // everything being recorded, and what it reads
    private final Button[] chips = new Button[CALLED.length];
    private HorizontalScrollView bar;
    private LinearLayout card; // what is being recorded, or what is known about the spot that was tapped
    private String[] spot; // null when none is
    private float[] spotAt;
    private Button nameButton;
    private Guide guide;
    private AlertDialog covered; // open while the camera sees nothing
    private boolean saidCovered, goAnyway;
    private Button walkButton, shareButton, mapsButton, testsButton;
    private String layer = Mapper.MAGNETIC, device = "", deviceName = "";
    private boolean front;
    private File afterAsking, afterInstall;
    private boolean installing, askInstall = true;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        saved = getSharedPreferences("settings", MODE_PRIVATE);
        layer = saved.getString("layer", Mapper.MAGNETIC);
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
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout heads = new LinearLayout(this);
        heads.setOrientation(LinearLayout.VERTICAL);
        heads.setPadding(side, Look.dp(this, 10), 0, Look.dp(this, 8));
        title = Look.text(this, "", 19, Look.PALE);
        title.setMaxLines(1);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        status = Look.text(this, "", 14, Look.DIM);
        status.setMinLines(2);
        heads.addView(title);
        heads.addView(status);
        top.addView(heads, new LinearLayout.LayoutParams(0, -2, 1));
        Button more = Look.button(this, "Options", false);
        more.setOnClickListener(v -> more());
        LinearLayout.LayoutParams m = new LinearLayout.LayoutParams(-2, -2);
        m.setMargins(Look.dp(this, 8), 0, Look.dp(this, 8), 0);
        top.addView(more, m);
        page.addView(top);
        map = new MapView(this);
        map.setContentDescription("Map");
        for (int i = 0; i < map.extra.length; i++) map.extra[i] = saved.getBoolean("extra" + i, MapView.TO_START[i]);
        LinearLayout halves = new LinearLayout(this);
        halves.setOrientation(LinearLayout.VERTICAL);
        halves.addView(map, new LinearLayout.LayoutParams(-1, 0, 1));
        other = new MapView(this);
        other.setContentDescription("Second map");
        other.setVisibility(View.GONE);
        halves.addView(other, new LinearLayout.LayoutParams(-1, 0, 1));
        FrameLayout middle = new FrameLayout(this);
        middle.addView(halves, new FrameLayout.LayoutParams(-1, -1));
        map.many = this::pick;
        map.explain = () -> explain(layer, !device.isEmpty());
        other.explain = () -> explain(beside, false);
        map.opened = c -> Saved.moment(this, c.moment, c.text);
        map.asked = at -> { spotAt = at; spot = at == null ? null : Here.tell(Session.current.picture, at[0], at[1], at[2], this::call); if (Session.current != null) refresh(); };
        LinearLayout list = card = new LinearLayout(this);
        int in = Look.dp(this, 12);
        list.setPadding(in, Look.dp(this, 10), in, Look.dp(this, 10));
        GradientDrawable box = new GradientDrawable();
        box.setColor(0xD90B0714);
        box.setCornerRadius(in);
        list.setBackground(box);
        list.setOnClickListener(v -> {
            if (spot != null) map.forget();
            else { folded = !folded; refresh(); }
        });
        list.setOrientation(LinearLayout.VERTICAL);
        LinearLayout columns = new LinearLayout(this);
        for (int i = 0; i < 2; i++) {
            now[i] = Look.text(this, "", 13, i == 0 ? Look.DIM : Look.PALE);
            now[i].setPadding(0, 0, Look.dp(this, 12), 0);
            columns.addView(now[i]);
        }
        list.addView(columns);
        nameButton = Look.chip(this, "Name this");
        nameButton.setOnClickListener(v -> nameSpot());
        LinearLayout.LayoutParams under = new LinearLayout.LayoutParams(-2, -2);
        under.topMargin = Look.dp(this, 8);
        list.addView(nameButton, under);
        FrameLayout.LayoutParams corner = new FrameLayout.LayoutParams(-2, -2);
        corner.setMarginStart(Look.dp(this, 4));
        middle.addView(list, corner);
        LinearLayout views = new LinearLayout(this);
        views.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < MapView.VIEWS.length; i++) {
            int view = i;
            Button b = Look.chip(this, MapView.VIEWS[i]);
            b.setOnClickListener(v -> map.look(view));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
            p.setMargins(0, 0, 0, Look.dp(this, 6));
            views.addView(b, p);
        }
        Button shown = Look.chip(this, "Layers");
        shown.setOnClickListener(v -> extras());
        views.addView(shown, new LinearLayout.LayoutParams(-1, -2));
        FrameLayout.LayoutParams right = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        right.setMarginEnd(Look.dp(this, 8));
        middle.addView(views, right);
        guide = new Guide(this);
        FrameLayout.LayoutParams low = new FrameLayout.LayoutParams(Look.dp(this, 108), Look.dp(this, 108), Gravity.BOTTOM | Gravity.END);
        low.setMarginEnd(Look.dp(this, 8));
        low.bottomMargin = Look.dp(this, 40); // clear of the ruler
        middle.addView(guide, low);
        map.keepClear(list, views, guide);
        page.addView(middle, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout row = new LinearLayout(this);
        row.setPadding(Look.dp(this, 4), 0, Look.dp(this, 4), 0);
        for (int i : ORDER) {
            chips[i] = Look.chip(this, CALLED[i]);
            chips[i].setOnClickListener(v -> { if (i == LAYERS.length) chooseDevice(); else layer(i); });
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
            p.setMargins(Look.dp(this, 4), Look.dp(this, 4), Look.dp(this, 4), Look.dp(this, 2));
            row.addView(chips[i], p);
        }
        Button soon = Look.chip(this, "Blips · soon");
        soon.setTextColor(0xFFFBE58A);
        soon.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle("Blips are coming")
                .setMessage("Brief changes in the magnetic field, sound, light and more, marked on the map where they happen.")
                .setPositiveButton("OK", null).show());
        LinearLayout.LayoutParams last = new LinearLayout.LayoutParams(-2, -2);
        last.setMargins(Look.dp(this, 4), Look.dp(this, 4), Look.dp(this, 4), Look.dp(this, 2));
        row.addView(soon, last);
        bar = new HorizontalScrollView(this);
        bar.setHorizontalScrollBarEnabled(false);
        bar.addView(row);
        walkButton = Look.button(this, "", true);
        walkButton.setOnClickListener(v -> { if (walking()) stop(); else askWhere(); });
        shareButton = Look.button(this, "Share", false);
        shareButton.setOnClickListener(v -> share());
        mapsButton = Look.button(this, "Saved", false);
        mapsButton.setOnClickListener(v -> maps());
        LinearLayout second = new LinearLayout(this);
        second.addView(walkButton, Look.cell(this, 2));
        second.addView(shareButton, Look.cell(this, 1));
        second.addView(mapsButton, Look.cell(this, 1));
        second.setPadding(Look.dp(this, 4), 0, Look.dp(this, 4), Look.dp(this, 4));
        testsButton = Look.chip(this, "");
        testsButton.setOnClickListener(v -> Checks.show(this, this::tests));
        LinearLayout.LayoutParams t = new LinearLayout.LayoutParams(-2, -2);
        t.setMargins(Look.dp(this, 8), Look.dp(this, 4), Look.dp(this, 8), 0);
        page.addView(testsButton, t);
        page.addView(bar);
        page.addView(second);
        page.addView(tabs());
        setContentView(page);
        if (Session.current == null) {
            File rescued = Maps.rescue(this);
            if (rescued != null) toast("Kept the walk that got cut off");
            List<File> all = Maps.all(this);
            open(all.isEmpty() ? null : all.get(0));
        } else if (walking()) hold(true);
        if (Walks.home == null) { // the phone closed the rest of the app to make room, so it starts over
            startActivity(new Intent(this, site.referralmarket.fieldplay.MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
            return;
        }
        handle(getIntent());
    }

    /** The same five along the bottom as everywhere else, with this one lit. */
    private LinearLayout tabs() {
        LinearLayout row = new LinearLayout(this);
        String[] names = {"Map", "Make", "Watch", "Devices", "More"};
        for (int i = 0; i < names.length; i++) {
            int tab = i;
            Button b = Look.button(this, names[i], false);
            b.setTextSize(13);
            b.setPadding(0, 0, 0, 0);
            b.setTextColor(i == 0 ? Look.PALE : Look.DIM);
            b.setTypeface(i == 0 ? android.graphics.Typeface.DEFAULT_BOLD : android.graphics.Typeface.DEFAULT);
            b.setSelected(i == 0);
            b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x55E9E1F7), null, new android.graphics.drawable.ColorDrawable(-1)));
            if (i > 0) b.setOnClickListener(v -> startActivity(new Intent(this, site.referralmarket.fieldplay.MainActivity.class)
                    .putExtra("tab", tab).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP)));
            row.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        }
        return row;
    }

    /** Nothing is behind the map but the rest of the app, so back leaves. */
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        moveTaskToBack(true);
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private static boolean walking() { return Session.current != null && Session.current.walking; }

    @Override protected void onNewIntent(Intent intent) { super.onNewIntent(intent); handle(intent); }

    private void handle(Intent intent) {
        if (intent == null) return;
        if (WalkService.STOP.equals(intent.getAction())) { intent.setAction(null); if (walking()) stop(); }
        boolean start = intent.getBooleanExtra("start", false), list = intent.getBooleanExtra("saved", false);
        intent.removeExtra("start"); // only once, not again when the screen is rebuilt
        intent.removeExtra("saved");
        if (start && !walking()) askWhere();
        if (list) {
            if (walking()) toast("Stop the walk first");
            else maps();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        site.referralmarket.fieldplay.UpdateScreen.checkQuietly(this); // the map is what opens first
        front = true;
        if (Session.current != null) Session.current.hide(false);
        if (installing) { installing = false; begin(afterInstall); }
        tests();
        draw.run();
    }

    @Override protected void onPause() {
        if (Session.current != null) Session.current.hide(true);
        stopTest();
        front = false; handler.removeCallbacks(draw); handler.removeCallbacks(tilt); super.onPause(); }

    @Override protected void onStop() {
        if (!isChangingConfigurations() && Walks.home != null) Walks.home.mapLeft();
        super.onStop();
    }

    /** The guide follows the hand, so it looks more often than the rest of the screen. */
    private final Runnable tilt = new Runnable() {
        @Override public void run() {
            handler.removeCallbacks(this);
            Session s = Session.current;
            float[] held = front && walking() ? s.held() : null;
            guide.setVisibility(held == null ? View.GONE : View.VISIBLE);
            if (held != null) guide.show(held, s.camera());
            if (front && walking()) handler.postDelayed(this, 80);
        }
    };

    private final Runnable draw = new Runnable() {
        @Override public void run() {
            handler.removeCallbacks(this);
            if (!front) return;
            refresh();
            handler.postDelayed(this, walking() || !Session.current.ready ? 200 : 1000);
        }
    };

    private void refresh() {
        Session s = Session.current;
        Mapper.Picture p = s.picture;
        map.show(p, layer, device, name(), s.walking);
        boolean two = !beside.isEmpty() && !s.walking;
        if ((other.getVisibility() == View.VISIBLE) != two) {
            other.setVisibility(two ? View.VISIBLE : View.GONE);
            map.share(two ? other : null);
        }
        if (two) {
            System.arraycopy(map.extra, 0, other.extra, 0, map.extra.length);
            other.show(p, beside, "", layerName(beside), false);
        }
        say(title, s.walking ? (adding == null ? "New map" : Maps.name(this, adding)) : showing != null ? Maps.name(this, showing) : example.equals("store.map") ? "Example store (made up)" : "Example home (made up)");
        String line = s.walking ? s.status : !s.ready ? "Opening" : Math.round(p.metres * 3.281) + " ft walked"
                + (p.walks > 1 ? " in " + p.walks + " walks" : "") + (p.walls.length == 0 ? ", no walls yet" : "");
        if (s.ready && !s.walking && empty(p)) line = "Nothing on this map for " + name().toLowerCase(java.util.Locale.US)
                + (layer.equals(Signals.WIFI) ? ". Turn Wi-Fi on before the next walk" : layer.equals(Signals.BLUETOOTH) ? ". Turn Bluetooth on before the next walk" : "");
        if (s.ready && !s.walking && spot == null) {
            String story = Here.story(p, layer, this::call);
            if (device.isEmpty() && !story.isEmpty()) line += "\n" + story;
        }
        if (s.ready && !s.walking && spot == null && !p.facts.isEmpty()) line += "\n" + (p.walks > 1 ? "Last walk: " : "") + p.facts;
        if (s.ready && !s.walking && p.newer) line += "\nFrom a newer version, update to see all of it";
        else if (s.ready && !s.walking && p.unread > 0) line += "\n" + p.unread + (p.unread == 1 ? " damaged line skipped" : " damaged lines skipped");
        say(status, line);
        String[] lines = spot != null ? spot : s.walking ? s.now() : new String[0];
        if (spot == null && folded && lines.length > 1) lines = new String[]{lines[0], "Tap for more\t"};
        card.setVisibility(lines.length == 0 ? View.GONE : View.VISIBLE);
        nameButton.setVisibility(spot != null && !s.walking && showing != null ? View.VISIBLE : View.GONE);
        cover(s.walking && s.blind());
        tilt.run();
        for (int c = 0; c < 2; c++) {
            StringBuilder b = new StringBuilder();
            for (String l : lines) b.append(b.length() == 0 ? "" : "\n").append(l.split("\t")[c]);
            say(now[c], b.toString());
        }
        for (int i = 0; i < chips.length; i++) Look.pick(chips[i], i == LAYERS.length ? !device.isEmpty() : device.isEmpty() && layer.equals(LAYERS[i]));
        say(walkButton, s.walking ? "Stop" : "Start");
        tests();
        mapsButton.setEnabled(!s.walking);
        mapsButton.setAlpha(s.walking ? 0.4f : 1);
        shareButton.setEnabled(!s.walking);
        shareButton.setAlpha(s.walking || showing == null ? 0.4f : 1);
    }

    private String layerName(String layer) {
        for (int i = 0; i < LAYERS.length; i++) if (LAYERS[i].equals(layer)) return CALLED[i];
        return name();
    }

    private void explain(String layer, boolean oneDevice) {
        new AlertDialog.Builder(this).setTitle(oneDevice ? deviceName : layerName(layer))
                .setMessage(Here.explain(layer, oneDevice)).setPositiveButton("OK", null).show();
    }

    /** What lies on top of the colours. */
    private void extras() {
        String[] rows = MapView.EXTRAS.clone();
        boolean[] on = map.extra.clone();
        new AlertDialog.Builder(this).setTitle("Show on the map")
                .setMultiChoiceItems(rows, on, (d, i, yes) -> {
                    map.extra[i] = yes;
                    saved.edit().putBoolean("extra" + i, yes).apply();
                    map.invalidate();
                    refresh();
                })
                .setPositiveButton("Done", null)
                .setNeutralButton(beside.isEmpty() ? "Compare two" : "One view", (d, w) -> {
                    if (!beside.isEmpty()) { beside = ""; refresh(); }
                    else if (walking()) toast("Stop the walk first");
                    else compare();
                }).show();
    }

    private void compare() {
        String[] rows = new String[LAYERS.length];
        for (int i = 0; i < rows.length; i++) rows[i] = CALLED[i];
        new AlertDialog.Builder(this).setTitle("Show underneath").setItems(rows, (d, i) -> {
            beside = LAYERS[i];
            refresh();
        }).show();
    }

    /** Several changes lay on one spot. */
    private void pick(List<Mapper.Dot> all) {
        String[] rows = new String[all.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = all.get(i).text;
        new AlertDialog.Builder(this).setTitle(rows.length + " changes here")
                .setItems(rows, (d, i) -> Saved.moment(this, all.get(i).moment, all.get(i).text))
                .setNegativeButton("Close", null).show();
    }

    private static void say(TextView where, String what) { if (!what.contentEquals(where.getText())) where.setText(what); }

    /** The name already on the tapped spot, or an empty one. */
    private String named() {
        for (Mapper.Named n : Session.current.picture.names)
            if (Math.hypot(n.x - spotAt[0], n.y - spotAt[1]) < Mapper.Named.NEAR) return n.text;
        return "";
    }

    private void nameSpot() {
        File f = showing;
        float[] at = spotAt;
        if (f == null || at == null) return;
        String old = named();
        EditText text = new EditText(this);
        text.setText(old);
        text.setSingleLine(true);
        text.setHint("Fridge, bed, router");
        text.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(24)});
        text.selectAll();
        LinearLayout box = new LinearLayout(this);
        int pad = Look.dp(this, 20);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(text, new LinearLayout.LayoutParams(-1, -2));
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Name this spot").setView(box)
                .setPositiveButton("Save", (d, w) -> { if (text.getText().toString().trim().length() > 0) put(f, at, text.getText().toString()); })
                .setNegativeButton("Cancel", null);
        if (!old.isEmpty()) b.setNeutralButton("Remove", (d, w) -> put(f, at, ""));
        b.show();
    }

    private void put(File f, float[] at, String name) {
        map.forget();
        Session.current.name(f, Mapper.name(at[0], at[1], at[2], name), () -> { if (front) refresh(); });
    }

    /** The plan as a picture to look at, or as a file another program can open and measure. */
    private void sharePlan() {
        if (showing == null) { toast("This one is only the example. Walk a map first"); return; }
        if (Session.current.picture.room.lines.length == 0) { toast("No walls on this map yet"); return; }
        new AlertDialog.Builder(this).setTitle("Share the floor plan as").setItems(new String[]{
                "Picture", "Drawing to scale (SVG)", "3D model (OBJ)"}, (d, i) -> {
            if (i == 0) sharePicture();
            else try {
                String name = planName() + (i == 1 ? ".svg" : ".obj");
                byte[] file = (i == 1 ? drawing() : Plans.obj(Session.current.picture.room)).getBytes(StandardCharsets.UTF_8);
                send(ShareFile.write(getApplicationContext(), name, file), ShareFile.type(name), "Share the floor plan");
            } catch (IOException e) { toast("Couldn't make the floor plan"); }
        }).show();
    }

    private String planName() { return "Omitter floor plan " + new SimpleDateFormat("yyyy-MM-dd HHmm", Locale.US).format(new Date()); }

    private String planTitle() {
        Mapper.Picture p = Session.current.picture;
        return Maps.name(this, showing) + (p.room.size[0] > 0 ? ", about " + Math.round(p.room.size[0] * 3.281) + " × " + Math.round(p.room.size[1] * 3.281) + " ft" : "");
    }

    private String drawing() {
        Mapper.Picture p = Session.current.picture;
        return Plans.svg(p.room, p.path, p.leapt, p.names, planTitle());
    }

    private void sharePicture() {
        Bitmap b = Bitmap.createBitmap(Math.max(1, map.getWidth()), Math.max(1, map.getHeight()), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(Look.NIGHT);
        map.plan(c, planTitle());
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, png);
        String name = planName() + ".png";
        try { send(ShareFile.write(getApplicationContext(), name, png.toByteArray()), "image/png", "Share the floor plan"); }
        catch (IOException e) { toast("Couldn't make the floor plan"); }
    }

    private void send(Uri file, String type, String title) {
        Intent send = new Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, file).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri("Map", file));
        startActivity(Intent.createChooser(send, title));
    }

    private boolean empty(Mapper.Picture p) { return device.isEmpty() && p.layer(layer).length == 0; }

    private String name() {
        if (!device.isEmpty()) return deviceName;
        for (int i = 0; i < LAYERS.length; i++) if (layer.equals(LAYERS[i])) return CALLED[i];
        return layer;
    }

    private void open(File file) {
        if (Session.current != null) Session.current.close();
        showing = file;
        device = "";
        Session s = Session.current = new Session(this);
        try {
            InputStream in = file == null ? getAssets().open(example) : new FileInputStream(file);
            s.open(in);
        } catch (IOException e) {
            s.ready = true;
            toast("That map won't open");
        }
        map.again();
        if (front) draw.run();
    }

    // walking

    private void askWhere() {
        if (showing == null) { begin(null); return; }
        new AlertDialog.Builder(this)
                .setTitle("Where does this walk go?")
                .setMessage("To add to this map, stand where its first walk began and face the same way.")
                .setPositiveButton("Add to this map", (d, w) -> begin(showing))
                .setNegativeButton("New map", (d, w) -> begin(null))
                .show();
    }

    private void begin(File old) {
        if (!saved.getBoolean("shown", false)) {
            howTo(() -> { saved.edit().putBoolean("shown", true).apply(); begin(old); });
            return;
        }
        if (!saved.contains("camera")) { askCamera(() -> begin(old)); return; }
        boolean camera = saved.getBoolean("camera", false);
        List<String> missing = Phone.missing(this, WANTED);
        if (!missing.isEmpty() && !saved.getBoolean("asked", false)) {
            saved.edit().putBoolean("asked", true).apply();
            afterAsking = old;
            requestPermissions(missing.toArray(new String[0]), 1);
            return;
        }
        if (camera && !Phone.granted(this, Manifest.permission.CAMERA)) {
            if (!cameraAsked) {
                cameraAsked = true;
                afterAsking = old;
                requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
                return;
            }
            camera = false; // they said no; the walk goes on without it
        }
        if (camera) {
            try {
                if (ArCoreApk.getInstance().requestInstall(this, askInstall) == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                    askInstall = false;
                    installing = true;
                    afterInstall = old;
                    return;
                }
            } catch (UnavailableException | RuntimeException e) {
                camera = false;
                toast(e instanceof UnavailableDeviceNotCompatibleException ? "This phone can't follow along by camera, so it goes by steps and echoes"
                        : "Going on without the camera");
            }
        }
        askInstall = true;
        cameraAsked = false;
        if (!goAnyway && askToTurnOn(old)) return;
        goAnyway = saidCovered = false;
        if (!Phone.granted(this, Manifest.permission.RECORD_AUDIO)) toast("Without the microphone there are no walls, only the floor");
        adding = old;
        device = "";
        Session.current.close();
        Session s = Session.current = new Session(this);
        s.walk(old, saved.getInt("chirps", Ears.AUTO), camera);
        startForegroundService(new Intent(this, WalkService.class));
        hold(true);
        draw.run();
    }

    private boolean cameraAsked;

    /** Says what is switched off that a walk would have used. False when there is nothing to say. */
    private boolean askToTurnOn(File old) {
        List<String> off = new ArrayList<>();
        String where = null;
        try {
            android.location.LocationManager places = getSystemService(android.location.LocationManager.class);
            if (Build.VERSION.SDK_INT >= 28 && places != null && !places.isLocationEnabled()) {
                off.add("Location");
                where = android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS;
            }
            android.net.wifi.WifiManager wifi = getApplicationContext().getSystemService(android.net.wifi.WifiManager.class);
            if (wifi != null && !wifi.isWifiEnabled() && !wifi.isScanAlwaysAvailable()) {
                off.add("Wi-Fi");
                if (where == null) where = android.provider.Settings.ACTION_WIFI_SETTINGS;
            }
            android.bluetooth.BluetoothManager radios = getSystemService(android.bluetooth.BluetoothManager.class);
            if (radios != null && radios.getAdapter() != null && !radios.getAdapter().isEnabled()) {
                off.add("Bluetooth");
                if (where == null) where = android.provider.Settings.ACTION_BLUETOOTH_SETTINGS;
            }
        } catch (RuntimeException ignored) { } // not allowed to look: walk as before
        if (off.isEmpty()) return false;
        String there = where;
        new AlertDialog.Builder(this).setTitle(String.join(" and ", off) + (off.size() == 1 ? " is off" : " are off"))
                .setPositiveButton("Turn on", (d, w) -> {
                    try { startActivity(new Intent(there)); } catch (ActivityNotFoundException e) { settings(); }
                })
                .setNegativeButton("Start anyway", (d, w) -> { goAnyway = true; begin(old); })
                .show();
        return true;
    }

    /** A camera cover is easy to forget, so it is said once a walk, and the message leaves when the camera can see. */
    private void cover(boolean blind) {
        if (!blind && covered != null) { covered.dismiss(); covered = null; }
        if (!blind || saidCovered || !front) return;
        saidCovered = true;
        covered = new AlertDialog.Builder(this).setTitle("The camera can't see")
                .setMessage("Is a cover still on it, or is it too dark?")
                .setPositiveButton("OK", null).show();
    }

    private void askCamera(Runnable then) {
        new AlertDialog.Builder(this).setTitle("Follow along by camera?")
                .setMessage("This makes the map far more accurate, and the camera adds the shape of the room. No pictures are kept. "
                        + "It uses more battery, and turns the flashlight on in a dim room. In a pocket, or where it still can't see, steps and echoes take over.\n\n"
                        + "This application runs on Google Play Services for AR (ARCore), which is provided by Google and governed by the Google Privacy Policy.")
                .setPositiveButton("Use the camera", (d, w) -> { saved.edit().putBoolean("camera", true).apply(); then.run(); })
                .setNegativeButton("Without it", (d, w) -> { saved.edit().putBoolean("camera", false).apply(); then.run(); })
                .show();
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == 1) begin(afterAsking); // starts either way, with what was allowed
        if (code == 2 && !Phone.granted(this, Manifest.permission.RECORD_AUDIO)) settings();
    }

    private void settings() {
        startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
    }

    /** While walking the phone is held the other way up, so the speaker and microphone face the room. */
    private void hold(boolean walking) {
        setRequestedOrientation(walking ? ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT : ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
        if (walking) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void stop() {
        String record = Session.current.record;
        Session.current.stop(file -> {
            File kept = file == null ? null : Maps.keep(getApplicationContext(), file, adding);
            Saved.link(getApplicationContext(), record, kept);
            if (kept != null) { showing = kept; broken(kept, false); }
            else toast(file == null ? "Nothing was mapped" : "Couldn't save this walk");
            if (kept == null) open(showing);
            if (front) refresh();
        });
        stopService(new Intent(this, WalkService.class));
        hold(false);
        refresh();
    }

    // sharing

    private byte[] picture() {
        Bitmap b = Bitmap.createBitmap(Math.max(1, map.getWidth()), Math.max(1, map.getHeight()), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(Look.NIGHT);
        map.draw(c);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.PNG, 100, out);
        return out.toByteArray();
    }

    /** Everything the app has, with the map as it looks now. The app packs it; this only hands over the picture. */
    private void share() {
        Intent everything = new Intent().setClassName(getPackageName(), "site.referralmarket.fieldplay.ShareAll");
        if (showing != null) {
            File now = new File(getCacheDir(), "map-now.png");
            try (OutputStream out = new FileOutputStream(now)) {
                out.write(picture());
                everything.putExtra("picture", now.getPath());
            } catch (IOException ignored) { } // it goes without one
            if (Session.current.picture.room.lines.length > 0) {
                also(everything, "drawing", "map-now.svg", drawing());
                also(everything, "model", "map-now.obj", Plans.obj(Session.current.picture.room));
            }
        }
        startActivity(everything);
    }

    private void also(Intent everything, String extra, String name, String text) {
        File now = new File(getCacheDir(), name);
        try (OutputStream out = new FileOutputStream(now)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            everything.putExtra(extra, now.getPath());
        } catch (IOException ignored) { } // it goes without it
    }

    // choices

    private void layer(int i) {
        device = "";
        layer = LAYERS[i];
        saved.edit().putString("layer", layer).apply();
        refresh();
    }

    private void chooseDevice() {
        List<Mapper.Device> list = new ArrayList<>();
        for (Mapper.Device d : Session.current.picture.devices) if (!d.kind.equals(Signals.CELL)) list.add(d);
        if (list.isEmpty()) { toast("No devices on this map"); return; }
        String[] rows = new String[list.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = call(list.get(i)) + "\n" + list.get(i).kind + ", " + list.get(i).best + " dBm at its strongest";
        new AlertDialog.Builder(this).setTitle("Device").setItems(rows, (d, i) -> {
            device = list.get(i).kind + list.get(i).address;
            deviceName = call(list.get(i));
            Session.current.choose(device);
            refresh();
        }).show();
    }

    private String call(Mapper.Device d) {
        String yours = Tags.label(this, d.kind, d.address, d.name);
        if (!yours.isEmpty()) return yours;
        if (!d.name.isEmpty()) return d.name;
        // only what can actually be told about it: no guessing at what sort of thing it is
        String tail = d.address.length() > 5 ? d.address.substring(d.address.length() - 5) : d.address;
        return "Unnamed " + d.kind + (d.best >= -55 ? ", strong" : d.best <= -80 ? ", faint" : "") + " (" + tail + ")";
    }

    /** Everything saved, in one list: the maps, and the timelines that went with no map. */
    private void maps() {
        List<File> all = Maps.all(this);
        List<Saved.Record> records = Saved.all(this);
        List<long[]> when = new ArrayList<>(); // time, which kind, which one
        for (int i = 0; i < all.size(); i++) {
            long at = all.get(i).lastModified();
            try { at = Long.parseLong(all.get(i).getName().replace(".gz", "")); } catch (NumberFormatException ignored) { }
            when.add(new long[]{at, 0, i});
        }
        java.util.Set<String> there = new java.util.HashSet<>();
        for (File f : all) there.add(f.getName());
        for (int i = 0; i < records.size(); i++)
            if (records.get(i).map == null || !there.contains(records.get(i).map)) when.add(new long[]{records.get(i).at, 1, i});
        when.sort((a, b) -> Long.compare(b[0], a[0]));
        List<String> names = new ArrayList<>();
        List<Runnable> does = new ArrayList<>();
        List<Runnable> removes = new ArrayList<>(); // one for each saved thing, which are the first rows
        for (long[] w : when) {
            if (w[1] == 1) {
                Saved.Record r = records.get((int) w[2]);
                names.add(r.title + "\nNo map. " + r.detail);
                does.add(() -> Saved.open(this, r));
                removes.add(() -> Saved.delete(this, r));
                continue;
            }
            File f = all.get((int) w[2]);
            int changes = 0;
            for (Saved.Record r : records) if (f.getName().equals(r.map)) changes += r.changes;
            names.add(Maps.name(this, f) + (changes == 0 ? "" : "\n" + changes + (changes == 1 ? " change" : " changes")));
            does.add(() -> open(f));
            removes.add(() -> { Saved.forget(this, f); Maps.delete(this, f); });
        }
        names.add("Example home (made up)");
        does.add(() -> { example = "example.map"; open(null); });
        names.add("Example store (made up)");
        does.add(() -> { example = "store.map"; open(null); });
        names.add("Open a map file");
        does.add(() -> pick(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 4));
        if (all.size() > 1) { names.add("Merge maps"); does.add(() -> merge(all)); }
        if (!records.isEmpty()) {
            names.add("Delete all timelines");
            does.add(() -> new AlertDialog.Builder(this).setTitle("Delete every timeline and its readings? The maps stay.")
                    .setPositiveButton("Delete", (d, w) -> Saved.deleteAll(this))
                    .setNegativeButton("Cancel", null).show());
        }
        ListView list = new ListView(this);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Saved").setView(list)
                .setPositiveButton("Delete", null).setNegativeButton("Close", null);
        if (showing != null) b.setNeutralButton("Change this one", null);
        list.setAdapter(new ArrayAdapter<>(b.getContext(), android.R.layout.simple_list_item_1, names));
        AlertDialog dialog = b.show();
        Button delete = dialog.getButton(AlertDialog.BUTTON_POSITIVE), other = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        delete.setVisibility(View.GONE);
        if (other != null) other.setOnClickListener(v -> {
            if (list.getChoiceMode() == ListView.CHOICE_MODE_MULTIPLE) {
                for (int i = 0; i < removes.size(); i++) list.setItemChecked(i, true);
                counted(dialog, delete, removes.size());
            } else { dialog.dismiss(); change(); }
        });
        list.setOnItemClickListener((parent, v, i, id) -> {
            if (list.getChoiceMode() == ListView.CHOICE_MODE_MULTIPLE) counted(dialog, delete, list.getCheckedItemCount());
            else { dialog.dismiss(); does.get(i).run(); }
        });
        // holding one turns the list into ticks, with only what can be deleted in it
        list.setOnItemLongClickListener((parent, v, i, id) -> {
            if (list.getChoiceMode() == ListView.CHOICE_MODE_MULTIPLE || i >= removes.size()) return false;
            list.setAdapter(new ArrayAdapter<>(b.getContext(), android.R.layout.simple_list_item_multiple_choice, names.subList(0, removes.size())));
            list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
            list.setItemChecked(i, true);
            list.setSelection(Math.max(0, i - 2));
            delete.setVisibility(View.VISIBLE);
            if (other != null) other.setText("All");
            counted(dialog, delete, 1);
            return true;
        });
        delete.setOnClickListener(v -> {
            SparseBooleanArray ticked = list.getCheckedItemPositions();
            List<Runnable> chosen = new ArrayList<>();
            for (int i = 0; i < removes.size(); i++) if (ticked.get(i)) chosen.add(removes.get(i));
            new AlertDialog.Builder(this).setTitle("Delete " + chosen.size() + "?")
                    .setMessage("Maps go with their timelines. This can't be undone.")
                    .setPositiveButton("Delete", (d, w) -> {
                        for (Runnable one : chosen) one.run();
                        dialog.dismiss();
                        if (showing != null && !showing.exists()) {
                            List<File> left = Maps.all(this);
                            open(left.isEmpty() ? null : left.get(0));
                        }
                        maps();
                    })
                    .setNegativeButton("Cancel", null).show();
        });
    }

    private void counted(AlertDialog dialog, Button delete, int n) {
        dialog.setTitle(n + " picked");
        delete.setEnabled(n > 0);
    }

    /** What was noticed while this map was walked, in order. */
    private void timelines(File map) {
        List<Saved.Record> mine = new ArrayList<>();
        for (Saved.Record r : Saved.all(this)) if (map.getName().equals(r.map)) mine.add(r);
        if (mine.isEmpty()) { toast("No timeline was kept for this map"); return; }
        if (mine.size() == 1) { Saved.open(this, mine.get(0)); return; }
        String[] names = new String[mine.size()];
        for (int i = 0; i < names.length; i++) names[i] = mine.get(i).title + "\n" + mine.get(i).detail;
        new AlertDialog.Builder(this).setTitle("Which walk?")
                .setItems(names, (d, i) -> Saved.open(this, mine.get(i)))
                .setNegativeButton("Close", null).show();
    }

    private void merge(List<File> all) {
        String[] names = new String[all.size()];
        boolean[] on = new boolean[names.length];
        for (int i = 0; i < names.length; i++) names[i] = Maps.name(this, all.get(i));
        new AlertDialog.Builder(this).setTitle("Merge which maps?")
                .setMultiChoiceItems(names, on, (d, i, yes) -> on[i] = yes)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Merge", (d, w) -> {
                    List<File> chosen = new ArrayList<>();
                    for (int i = 0; i < on.length; i++) if (on[i]) chosen.add(all.get(i));
                    if (chosen.size() < 2) { toast("Pick at least two"); return; }
                    AlertDialog busy = new AlertDialog.Builder(this).setMessage("Comparing the walls").setCancelable(false).show();
                    new Thread(() -> {
                        int[] why = new int[chosen.size()];
                        java.util.Arrays.fill(why, Merge.NO_MATCH);
                        File made = null;
                        try { made = Maps.merge(getApplicationContext(), chosen, why); } catch (RuntimeException | OutOfMemoryError ignored) { }
                        File got = made;
                        handler.post(() -> { if (!isDestroyed()) { busy.dismiss(); merged(got, chosen, why); } });
                    }).start();
                }).show();
    }

    private void merged(File made, List<File> chosen, int[] why) {
        StringBuilder names = new StringBuilder();
        boolean walls = false;
        for (int i = 0; i < why.length; i++) {
            if (why[i] == Merge.IN || made == null && why[i] == Merge.PARTLY) continue;
            walls |= why[i] == Merge.NO_MATCH || why[i] == Merge.SHORT;
            names.append("\n").append(Maps.name(this, chosen.get(i))).append(": ").append(Merge.said(why[i]));
        }
        if (made != null && !walking()) open(made);
        if (made != null && names.length() == 0) { toast("Merged. The separate maps are still in Saved"); return; }
        new AlertDialog.Builder(this).setTitle(made == null ? "Not merged" : "Left some out")
                .setMessage((made == null ? "Nothing to add to the cleanest one:" : "Merged the rest. The separate maps are still in Saved.")
                        + names + (walls ? "\n\nIt goes by the walls, so it needs the camera on and about 100 ft of walking in each map." : ""))
                .setPositiveButton("Close", null).show();
    }

    /** Offers to take a walk apart where the camera lost its place. */
    private void broken(File f, boolean asked) {
        new Thread(() -> {
            int n = Maps.pieces(f).size();
            handler.post(() -> {
                if (isDestroyed() || isFinishing()) return;
                if (n == 0) { if (asked) toast("No place to split this one"); return; }
                new AlertDialog.Builder(this).setTitle("The camera lost its place")
                        .setMessage((n == 1 ? "Only one part of this walk is good enough to be a map." : n + " parts of this walk don't line up with each other, but each makes a map of its own.")
                                + " The whole walk stays in Saved too.")
                        .setNegativeButton("Leave it", null)
                        .setPositiveButton(n == 1 ? "Keep the good part" : "Split into " + n, (d, w) -> new Thread(() -> {
                            List<File> made = Maps.split(getApplicationContext(), f);
                            handler.post(() -> { if (made.isEmpty()) toast("Couldn't split it"); else if (!walking() && !isDestroyed()) open(made.get(0)); });
                        }).start()).show();
            });
        }).start();
    }

    private void change() {
        File f = showing;
        new AlertDialog.Builder(this).setTitle(Maps.name(this, f))
                .setItems(new String[]{"Rename", "Delete", "Split where the camera got lost", "Timeline"}, (d, i) -> {
                    if (i == 3) timelines(f);
                    if (i == 2) broken(f, true);
                    if (i == 0) rename(f);
                    if (i == 1) new AlertDialog.Builder(this).setTitle("Delete " + Maps.name(this, f) + "?")
                            .setPositiveButton("Delete", (x, w) -> {
                                Saved.forget(this, f);
                                Maps.delete(this, f);
                                List<File> left = Maps.all(this);
                                open(left.isEmpty() ? null : left.get(0));
                            })
                            .setNegativeButton("Cancel", null).show();
                }).show();
    }

    private void rename(File f) {
        EditText text = new EditText(this);
        text.setText(Maps.name(this, f));
        text.setSingleLine(true);
        text.selectAll();
        LinearLayout box = new LinearLayout(this);
        int pad = Look.dp(this, 20);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(text, new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(this).setTitle("Rename").setView(box)
                .setPositiveButton("Save", (d, w) -> { if (text.length() > 0) { Maps.rename(this, f, text.getText().toString()); refresh(); } })
                .setNegativeButton("Cancel", null).show();
    }

    private void pick(Intent intent, int request) {
        try { startActivityForResult(intent, request); } catch (ActivityNotFoundException e) { toast("This phone has no file picker"); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (request == 4) {
            toast("Opening the map");
            new Thread(() -> {
                File map = null;
                try { map = Maps.bring(getApplicationContext(), getContentResolver().openInputStream(uri), called(uri)); }
                catch (IOException | RuntimeException ignored) { }
                File got = map;
                handler.post(() -> {
                    if (got == null) toast("There's no map in that file");
                    else if (!walking() && !isDestroyed()) open(got);
                });
            }).start();
        }
    }

    /** What a picked file is called, without its ending. */
    private String called(Uri uri) {
        String name = null;
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        }
        name = name == null ? "" : name.replaceAll("\\.(zip|txt|gz)$", "").trim();
        return name.isEmpty() ? "Map" : name.length() > 60 ? name.substring(0, 60) : name;
    }

    /** Out of the way while walking, and gone once every test is ticked. They stay under Options. */
    private void tests() {
        int left = Checks.left(this);
        say(testsButton, "Tests · " + left + " left");
        testsButton.setVisibility(left == 0 || walking() ? View.GONE : View.VISIBLE);
    }

    private void more() {
        String[] kinds = {"automatic", "silent only", "audible allowed"};
        new AlertDialog.Builder(this).setTitle("Options").setItems(new String[]{"How to walk a map",
                "Chirps: " + kinds[saved.getInt("chirps", Ears.AUTO)], "Camera: " + (saved.getBoolean("camera", false) ? "on" : "off"),
                "Permissions", "Share floor plan or 3D model", "Test chirps at a wall",
                "Flashlight when dark: " + (saved.getBoolean("torch", true) ? "on" : "off"), "Tests"}, (d, i) -> {
            if (i == 7) Checks.show(this, this::tests);
            if (i == 5) { if (walking()) toast("Stop the walk first"); else testChirps(); }
            if (i == 4) { if (walking()) toast("Stop the walk first"); else sharePlan(); }
            if (i == 0) howTo(null);
            if (i == 1) chirps();
            if (i == 2) askCamera(() -> { if (walking()) toast("Starts with the next walk"); });
            if (i == 3) settings();
            if (i == 6) {
                boolean on = !saved.getBoolean("torch", true);
                saved.edit().putBoolean("torch", on).apply();
                toast("Flashlight when dark is " + (on ? "on" : "off"));
            }
        }).show();
    }

    private void chirps() {
        new AlertDialog.Builder(this).setTitle("Chirps").setSingleChoiceItems(new String[]{"Automatic: silent unless none works well",
                "Silent only: too high for most adults, but pets may hear it", "Audible allowed: takes whichever works best"}, saved.getInt("chirps", Ears.AUTO), (d, i) -> {
            saved.edit().putInt("chirps", i).remove(Ears.PICKED).apply(); // a new choice starts over
            d.dismiss();
            if (walking()) toast("Starts with the next walk");
        }).show();
    }

    private Ears testing;

    private void testChirps() {
        if (!Phone.granted(this, Manifest.permission.RECORD_AUDIO)) { requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 2); return; }
        new AlertDialog.Builder(this).setTitle("Test chirps")
                .setMessage("Point the charging end at a bare wall, about 3 ft away, and hold still for 20 seconds.")
                .setPositiveButton("Start", (d, w) -> runTest())
                .setNegativeButton("Cancel", null).show();
    }

    private void runTest() {
        AlertDialog shown = new AlertDialog.Builder(this).setTitle("Test chirps").setMessage("Starting")
                .setNegativeButton("Cancel", null).create();
        Ears ears = testing = new Ears(getApplicationContext(), saved.getInt("chirps", Ears.AUTO), null);
        shown.setOnDismissListener(d -> { if (testing == ears) stopTest(); });
        shown.setCanceledOnTouchOutside(false);
        shown.show();
        ears.test(new Ears.Test() {
            private void say(String words) {
                handler.post(() -> {
                    if (testing != ears) return;
                    shown.setMessage(words);
                });
            }
            @Override public void step(int at, int of) { say("Trying chirp " + at + " of " + of); }
            @Override public void done(Chirp best) {
                say(best == null ? "Couldn't hear a wall. Move a little closer to a bare one and try again."
                        : "Best here: " + best.lowHz / 1000 + " to " + best.highHz / 1000 + " kHz, "
                        + (best.lowHz >= 17500 ? "silent to most adults" : "you can hear it") + ". Walks will use it.");
                handler.post(() -> { if (testing == ears && shown.isShowing()) shown.getButton(AlertDialog.BUTTON_NEGATIVE).setText("Done"); });
            }
            @Override public void failed() { say("Couldn't use the microphone."); }
        });
    }

    private void stopTest() {
        Ears ears = testing;
        testing = null;
        if (ears != null) ears.stop();
    }

    private void howTo(Runnable then) {
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("How to walk a map")
                .setMessage("For walls: turn the phone around so the charging port points away from you. The screen flips to match. "
                        + "The bottom edge works like a flashlight for sound. Point it where you're going while you walk. Every few steps, stop and "
                        + "turn it slowly all the way around. Turning while you walk smears the walls. "
                        + "With the camera on, roll it about halfway onto its side, so the camera sees the walls and not just the floor. "
                        + "The little phone in the corner turns green when you're holding it well.\n\n"
                        + "To mark a wall for certain, tap the charging port end on it. Taps show as gold pins.\n\n"
                        + "For everything else: put it in your pocket and walk laps. It sees no walls in there, but each lap over the same ground "
                        + "makes the floor map cleaner.\n\n"
                        + "Electric hum only shows where current is flowing. It can't tell you whether wiring or an appliance is safe.")
                .setPositiveButton(then == null ? "Close" : "Start", (d, w) -> { if (then != null) then.run(); });
        b.show();
    }
}
