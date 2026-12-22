package site.referralmarket.fieldplay;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.StatusBarManager;
import android.content.ComponentName;
import android.graphics.drawable.Icon;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.os.BatteryManager;
import android.os.PowerManager;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.WindowInsets;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

public class MainActivity extends Activity {
    private static final class Change {
        final int signal; final String text; final Config suspect;
        String verdict; // null until checked
        Change(int signal, String text, Config suspect) { this.signal = signal; this.text = text; this.suspect = suspect; }
    }

    private final Config config = new Config(); // what the buttons and sliders ask for
    private final Button[] buttons = new Button[Config.NAMES.length];
    private final List<Change> changes = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Engine engine;
    private Watcher watcher;
    private Finder finder;
    private Sweep sweep;
    private int runSec, meter = Watcher.MAGNETIC;
    private Button watchButton, allButton, devicesButton;
    private TextView summary;
    private boolean showAll, asked, startAllPending, manualStart, autoCheck = true;
    private static final int SCAN_MS = 45000;
    private Known known;
    private SeekBar onBar, offBar, hzBar, rightBar, strengthBar;
    private Button stereoButton, colorButton;
    private boolean shuffling;
    private Watcher.Device seeking;
    private ToneGenerator beeper;
    private double seekSmooth, seekThen;
    private long seekHeard, seekCompared;
    private String seekTrend = "";
    private final Random random = new Random();
    private Change testing;
    private final Map<Integer, Config> confirmed = new HashMap<>();
    private Change hunting;
    private Config huntCause;
    private boolean huntOn;
    private double huntSum;
    private int huntCount;
    private String huntLastOn = "—", huntLastOff = "—";
    private final Map<Integer, String> checked = new HashMap<>();
    private final TextView[] tells = new TextView[4];
    private TextView[] tiles;
    private long lastOutputChange, watchStarted;
    private TextView status, reading, lastChange;
    private Graph graph;
    private Dialog flash;
    private View flashView;

    private final Runnable timeUp = this::stopAll;

    private final Runnable refresh = new Runnable() {
        private int turn;
        @Override public void run() {
            if (watcher.running() && watcher.signals.get(meter).seen) {
                Watcher.Signal g = watcher.signals.get(meter);
                graph.add(g.value);
                reading.setText(String.format(Locale.US, "%s: %.2f %s", g.name, g.value, g.unit));
            }
            if (hunting != null) huntSample();
            if (turn % 10 == 0) autoNext();
            if (turn++ % 5 == 0) { paintSignals(); paintTells(); }
            handler.postDelayed(this, 100);
        }
    };

    /** Quiet unless something changed: steady signals stay hidden until asked for. */
    private void paintSignals() {
        long now = SystemClock.elapsedRealtime();
        int steady = 0, changed = 0;
        for (int i = 0; i < tiles.length; i++) {
            Watcher.Signal g = watcher.signals.get(i);
            boolean live = watcher.running() && g.seen;
            long since = now - g.changedAt;
            boolean recent = live && g.changedAt > 0 && since < 20000;
            int color = !live ? Look.GREY : recent && since < 8000 ? Look.RED : recent ? Look.AMBER : Look.GREY;
            if (recent) changed++; else if (live) steady++;
            tiles[i].setVisibility(showAll || recent || (live && i == meter) ? View.VISIBLE : View.GONE);
            if (tiles[i].getVisibility() == View.GONE) continue;
            tiles[i].setText(g.name + "   " + (live ? String.format(Locale.US, "%.2f %s", g.value, g.unit) : "—"));
            Integer old = (Integer) tiles[i].getTag();
            int key = color + (i == meter ? 1 : 0);
            if (old == null || old != key) {
                tiles[i].setTag(key);
                Look.press(this, tiles[i], color == Look.RED ? 0xE65A1F1F : Look.CARD, color, i == meter ? 3 : 1.5f);
            }
        }
        summary.setText(watcher.running() ? changed + " changed   •   " + steady + " steady" : "Not watching");
        devicesButton.setText("Devices heard: " + watcher.found.size());
    }

    private List<Watcher.Device> heard() {
        List<Watcher.Device> list = new ArrayList<>(watcher.found.values());
        list.sort((x, y) -> y.strength - x.strength);
        return list;
    }

    private static String row(Watcher.Device d) {
        String near = d.strength > -55 ? "very close" : d.strength > -70 ? "near" : d.strength > -85 ? "far" : "faint";
        return (d.name.isEmpty() ? "Unnamed" : d.name) + "\n" + d.kind + "  •  " + near
                + " (" + d.strength + " dBm)  •  " + d.address;
    }

    private void showDevices() {
        if (watcher.found.isEmpty()) { toast("Nothing heard yet. Start watching"); return; }
        List<Watcher.Device> list = heard();
        String[] rows = new String[list.size()];
        boolean[] ticked = new boolean[rows.length];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = row(list.get(i));
            ticked[i] = known.has(list.get(i));
        }
        new AlertDialog.Builder(this).setTitle("Ticked = known")
                .setMultiChoiceItems(rows, ticked, (d, i, on) -> ticked[i] = on)
                .setPositiveButton("Save", (d, w) -> {
                    for (int i = 0; i < ticked.length; i++) known.set(list.get(i), ticked[i]);
                    known.save();
                    toast("Saved");
                })
                .setNeutralButton("All are known", (d, w) -> markKnown(list))
                .setNegativeButton("Close", null)
                .show();
    }

    private void markKnown(List<Watcher.Device> list) {
        for (Watcher.Device d : list) known.set(d, true);
        known.save();
        toast(list.size() + " added to known");
    }

    /** Fresh listen plus every output, then report whatever is not on the known list. */
    private void fullScan() {
        stopAll();
        watcher.stop();
        checked.clear();
        startAll();
        if (config.has(Config.HOTSPOT)) { // the hotspot gets in the way of listing Wi-Fi
            config.mask &= ~(1 << Config.HOTSPOT);
            paint(Config.HOTSPOT);
            changedSettings();
        }
        handler.removeCallbacks(scanDone);
        handler.postDelayed(scanDone, SCAN_MS);
        showStatus("FULL SCAN\nListening for " + SCAN_MS / 1000 + " seconds. Keep this screen open.");
    }

    private final Runnable scanDone = this::showNew;

    private void showNew() {
        if (finder.running()) { stopTest(); changedSettings(); }
        showStatus("");
        List<Watcher.Device> fresh = new ArrayList<>();
        int unnamed = 0, familiar = 0;
        for (Watcher.Device d : heard()) {
            if (known.has(d)) { familiar++; continue; }
            fresh.add(d);
            if (d.name.isEmpty()) unnamed++;
        }
        if (fresh.isEmpty()) { toast("Nothing new. " + familiar + " known devices heard"); return; }
        fresh.sort((x, y) -> x.name.isEmpty() == y.name.isEmpty() ? y.strength - x.strength : x.name.isEmpty() ? 1 : -1);
        String[] rows = new String[fresh.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = row(fresh.get(i));
        new AlertDialog.Builder(this)
                .setTitle(rows.length + " new (" + unnamed + " unnamed), " + familiar + " known")
                .setItems(rows, null)
                .setPositiveButton("Close", null)
                .setNeutralButton("All are known", (d, w) -> markKnown(fresh))
                .setNegativeButton("Choose", (d, w) -> showDevices())
                .show();
    }

    private void newEffect(String effect, String answer) {
        if (known.hasEffect(effect)) return;
        new AlertDialog.Builder(this)
                .setTitle("It can reliably affect: " + effect)
                .setMessage(answer)
                .setPositiveButton("Close", null)
                .setNeutralButton("Add to known", (d, w) -> { known.addEffect(effect); known.save(); })
                .show();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (ScanTile.SCAN.equals(intent.getAction())) fullScan();
    }

    /** The phone's own tells. Red means wait. */
    private void paintTells() {
        long now = SystemClock.elapsedRealtime();

        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        float temp = battery == null ? 0 : battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f;
        int level = battery == null ? 100 : battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 100);
        int thermal = getSystemService(PowerManager.class).getCurrentThermalStatus();
        int heat = temp >= 42 || thermal >= PowerManager.THERMAL_STATUS_MODERATE ? Look.RED
                : temp >= 38 || thermal == PowerManager.THERMAL_STATUS_LIGHT ? Look.AMBER : Look.GREEN;
        tell(0, "Heat\n" + Math.round(temp) + "°C", heat);
        tell(1, "Battery\n" + level + "%", level <= 15 ? Look.RED : level <= 30 ? Look.AMBER : Look.GREEN);

        // Settled: a few quiet seconds since the outputs or any signal last changed
        long wait = 0;
        if (watcher.running()) {
            long latest = lastOutputChange;
            // only outputs and handling count, so high sensitivity cannot hold this red forever
            latest = Math.max(latest, watcher.signals.get(Watcher.MOVE).changedAt);
            latest = Math.max(latest, watcher.signals.get(Watcher.TURN).changedAt);
            wait = Math.max(latest + 8000 - now, watchStarted + 10000 - now);
        }
        if (!watcher.running()) tell(2, "Senses\noff", Look.GREY);
        else if (wait > 0) tell(2, "Settling\nwait " + (wait + 999) / 1000 + " s", Look.RED);
        else tell(2, "Settled\nready", Look.GREEN);

        int worst = heat == Look.RED || (watcher.running() && wait > 0) ? Look.RED
                : heat == Look.AMBER || level <= 15 ? Look.AMBER : Look.GREEN;
        tell(3, worst == Look.RED ? "WAIT" : worst == Look.AMBER ? "EASY" : "GO", worst);
    }

    private void tell(int i, String text, int color) {
        tells[i].setText(text);
        tells[i].setBackground(Look.box(this, color == Look.GREY ? Look.CARD : (color & 0x00FFFFFF) | 0x55000000, color, 2));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        engine = new Engine(this, this::showFlash, text -> {
            save(new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + "  Problem: " + text);
            toast(text);
        });
        watcher = new Watcher(this, this::noticed);
        watcher.arrival = d -> save(new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + "  Heard " + d.kind + ": " + (d.name.isEmpty() ? "Unnamed" : d.name)
                + " " + d.address + " (" + d.strength + " dBm)");
        finder = new Finder(engine, watcher, this::showStatus, this::found);
        sweep = new Sweep(engine, watcher, this::showStatus, report -> { stopAll(); found(report); });
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        known = new Known(this);
        buildScreen();
        if (ScanTile.SCAN.equals(getIntent().getAction())) {
            setIntent(new Intent(this, MainActivity.class)); // do not scan again if the screen is rebuilt
            handler.post(this::fullScan);
        }
        getSystemService(AudioManager.class).registerAudioDeviceCallback(new AudioDeviceCallback() {
            @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
                if (engine.plugged() == null && (config.has(Config.COIL) || finder.running())) stopAll();
            }
        }, handler);
        refresh.run();
    }

    @Override protected void onStop() {
        stopAll();
        watcher.stop();
        watchButton.setText("Start watching");
        super.onStop();
    }

    private static final String[] TABS = {"Make", "Watch", "Devices", "More"};
    private final Button[] tabButtons = new Button[TABS.length];
    private final LinearLayout[] panels = new LinearLayout[TABS.length];
    private ScrollView scroll;

    private void buildScreen() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setOnApplyWindowInsetsListener((v, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(Look.dp(this, 12) + bars.left, bars.top, Look.dp(this, 12) + bars.right, bars.bottom);
            return insets;
        });

        TextView title = Look.text(this, "F I E L D   P L A Y", 22, Look.GOLD);
        title.setTypeface(Typeface.SERIF);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, Look.dp(this, 14), 0, Look.dp(this, 8));
        page.addView(title);

        LinearLayout bar = new LinearLayout(this); // stays put while the rest scrolls
        for (int i = 0; i < tells.length; i++) {
            tells[i] = Look.text(this, "", 13, Look.CREAM);
            tells[i].setGravity(Gravity.CENTER);
            tells[i].setMinHeight(Look.dp(this, 52));
            bar.addView(tells[i], Look.cell(this, 0, 1));
        }
        page.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        status = text(page, "");
        status.setBackground(Look.box(this, Look.CARD, Look.GOLD, 2));
        status.setVisibility(View.GONE);

        // the two things needed from anywhere stay on top
        LinearLayout always = row(page);
        allButton = Look.button(this, "Start all");
        allButton.setOnClickListener(v -> { if (config.mask != 0 || finder.running() || hunting != null || seeking != null) stopAll(); else startAll(); });
        always.addView(allButton, Look.cell(this, 0, 1));
        Button mark = Look.button(this, "It happened");
        mark.setOnClickListener(v -> happened());
        always.addView(mark, Look.cell(this, 0, 1));

        LinearLayout tabBar = row(page);
        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setPadding(0, 0, 0, Look.dp(this, 24));
        scroll = new ScrollView(this);
        for (int i = 0; i < TABS.length; i++) {
            final int tab = i;
            tabButtons[i] = Look.button(this, TABS[i]);
            tabButtons[i].setTextSize(14);
            tabButtons[i].setPadding(0, Look.dp(this, 10), 0, Look.dp(this, 10));
            tabButtons[i].setOnClickListener(v -> showTab(tab));
            tabBar.addView(tabButtons[i], Look.cell(this, 0, 1));
            panels[i] = new LinearLayout(this);
            panels[i].setOrientation(LinearLayout.VERTICAL);
            holder.addView(panels[i], new LinearLayout.LayoutParams(-1, -2));
        }

        // MAKE: what the phone puts out
        LinearLayout root = panels[0];
        root.addView(Look.heading(this, "TAP TO TURN ON OR OFF"));
        LinearLayout row = null;
        for (int i = 0; i < Config.NAMES.length; i++) {
            final int mode = i;
            if (i % 2 == 0) row = row(root);
            buttons[i] = Look.button(this, "");
            buttons[i].setOnClickListener(v -> toggle(mode));
            row.addView(buttons[i], Look.cell(this, 0, 1));
            paint(i);
        }
        row = row(root);
        half(row, "Presets", this::showPresets);
        half(row, "Shuffle (bored mode)", this::startShuffle);

        root.addView(Look.heading(this, "TIMING AND TONE"));
        onBar = slider(root, 198, 48, p -> config.onMs = 20 + p * 10, () -> "On: " + config.onMs + " ms");
        offBar = slider(root, 198, 48, p -> config.offMs = 20 + p * 10, () -> "Off: " + config.offMs + " ms");
        hzBar = slider(root, 1000, 447, p -> config.hz = pitch(p), () -> "Pitch (speaker, left coil): " + Math.round(config.hz) + " Hz");
        rightBar = slider(root, 1000, 506, p -> config.rightHz = pitch(p), () -> "Pitch (right coil): " + Math.round(config.rightHz) + " Hz");
        strengthBar = slider(root, 100, 40, p -> config.strength = p, () -> "Strength: " + config.strength + "%");
        slider(root, 120, 0, p -> runSec = p, () -> runSec == 0 ? "Run: until stopped" : "Run: " + runSec + " s");

        stereoButton = button(root, Config.STEREO[0], () -> {
            config.stereo = (config.stereo + 1) % Config.STEREO.length;
            stereoButton.setText(Config.STEREO[config.stereo]);
            changedSettings();
        });
        colorButton = button(root, "Screen color: white", () -> {
            config.color = (config.color + 1) % Config.COLORS.length;
            colorButton.setText("Screen color: " + Config.COLORS[config.color]);
            changedSettings();
        });
        button(root, "Coil how-to", this::showHowTo);


        // WATCH: what the phone notices
        root = panels[1];
        root.addView(Look.heading(this, "LIVE"));
        watchButton = button(root, "Start watching", this::watch);
        summary = text(root, "Not watching");
        reading = text(root, "");
        graph = new Graph(this);
        root.addView(graph, new LinearLayout.LayoutParams(-1, Look.dp(this, 130)));
        Button[] all = new Button[1];
        all[0] = button(root, "Show all signals", () -> {
            showAll = !showAll;
            all[0].setText(showAll ? "Show only changes" : "Show all signals");
            paintSignals();
        });
        tiles = new TextView[watcher.signals.size()];
        for (int i = 0; i < tiles.length; i++) {
            final int signal = i;
            tiles[i] = Look.text(this, "", 13, Look.CREAM);
            tiles[i].setGravity(Gravity.CENTER);
            tiles[i].setPadding(Look.dp(this, 6), Look.dp(this, 10), Look.dp(this, 6), Look.dp(this, 10));
            tiles[i].setOnClickListener(v -> { meter = signal; reading.setText(""); graph.clear(); });
            LinearLayout.LayoutParams each = new LinearLayout.LayoutParams(-1, -2);
            each.setMargins(Look.dp(this, 4), Look.dp(this, 3), Look.dp(this, 4), Look.dp(this, 3));
            root.addView(tiles[i], each);
        }


        root.addView(Look.heading(this, "CHANGES"));
        lastChange = text(root, "");
        row = row(root);
        half(row, "Find the cause", this::showChanges);
        half(row, "Sweep", this::startSweep);
        Button[] auto = new Button[1];
        auto[0] = button(root, "Auto check: on", () -> {
            autoCheck = !autoCheck;
            auto[0].setText(autoCheck ? "Auto check: on" : "Auto check: off");
            if (!autoCheck && testing != null) { stopTest(); changedSettings(); }
        });
        slider(root, 50, 20, p -> watcher.sensitivity = Math.max(1, p) / 10f,
                () -> "Sensitivity: " + watcher.sensitivity);
        row = row(root);
        half(row, "Share log", this::shareLog);
        half(row, "Clear log", this::confirmClear);

        // DEVICES: what is around
        root = panels[2];
        root.addView(Look.heading(this, "AROUND YOU"));
        button(root, "Full scan", this::fullScan);
        devicesButton = button(root, "Devices heard: 0", this::showDevices);
        button(root, "Warmer / colder finder", this::chooseSeek);

        // MORE: set up and reports
        root = panels[3];
        root.addView(Look.heading(this, "SET UP AND REPORTS"));
        button(root, "Coil how-to", this::showHowTo);
        if (Build.VERSION.SDK_INT >= 33) button(root, "Add Full scan to quick settings", () ->
                getSystemService(StatusBarManager.class).requestAddTileService(
                        new ComponentName(this, ScanTile.class), "Full scan",
                        Icon.createWithResource(this, R.drawable.tile), getMainExecutor(), result -> { }));
        button(root, "Share phone report", () -> share("Share phone report", PhoneReport.build(this)));
        button(root, "Forget known list", () -> new AlertDialog.Builder(this)
                .setTitle("Forget known list?")
                .setPositiveButton("Forget", (d, w) -> known.clear())
                .setNegativeButton("Cancel", null)
                .show());

        scroll.addView(holder);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        showTab(0);
        setContentView(page);
    }

    private void showTab(int tab) {
        for (int i = 0; i < TABS.length; i++) {
            boolean on = i == tab;
            panels[i].setVisibility(on ? View.VISIBLE : View.GONE);
            tabButtons[i].setTextColor(on ? Look.CREAM : 0xFFC9D9D4);
            Look.press(this, tabButtons[i], on ? Look.TEAL : Look.CARD, on ? Look.GOLD : 0x60D9B66F, on ? 3 : 1);
        }
        scroll.scrollTo(0, 0);
    }

    private void half(LinearLayout row, String label, Runnable action) {
        Button b = Look.button(this, label);
        b.setOnClickListener(v -> action.run());
        row.addView(b, Look.cell(this, 0, 1));
    }

    private LinearLayout row(LinearLayout root) {
        LinearLayout row = new LinearLayout(this);
        root.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private static double pitch(int p) { return 20 * Math.pow(1000, p / 1000.0); }

    private Button button(LinearLayout root, String label, Runnable action) {
        Button b = Look.button(this, label);
        b.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(Look.dp(this, 4), Look.dp(this, 4), Look.dp(this, 4), Look.dp(this, 4));
        root.addView(b, p);
        return b;
    }

    private TextView text(LinearLayout root, String value) {
        TextView t = Look.text(this, value, 15, Look.CREAM);
        t.setPadding(Look.dp(this, 8), Look.dp(this, 4), Look.dp(this, 8), Look.dp(this, 4));
        root.addView(t);
        return t;
    }

    private interface Label { String get(); }

    private SeekBar slider(LinearLayout root, int max, int start, IntConsumer apply, Label label) {
        TextView t = text(root, "");
        SeekBar bar = new SeekBar(this);
        bar.setMax(max);
        bar.setProgress(start);
        apply.accept(start);
        t.setText(label.get());
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                apply.accept(p);
                t.setText(label.get());
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { changedSettings(); }
        });
        root.addView(bar);
        return bar;
    }

    private void toggle(int mode) {
        if (finder.running() || sweep.running() || hunting != null) { stopAll(); return; }
        if (!config.has(mode) && !ready(mode)) return;
        if (shuffling) { shuffling = false; handler.removeCallbacks(shuffleTick); showStatus(""); }
        config.mask ^= 1 << mode;
        paint(mode);
        changedSettings();
    }

    /** Everything that can run right now. Screen flash is left out because it hides the app. */
    private void startAll() {
        List<String> missing = new ArrayList<>();
        if (!watcher.running()) {
            for (String p : new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}) {
                if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) missing.add(p);
            }
        }
        String[] needed = Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.NEARBY_WIFI_DEVICES}
                : new String[]{Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION};
        for (String p : needed) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) missing.add(p);
        // ask once; after that, run with whatever was allowed
        if (!missing.isEmpty() && !asked) {
            asked = true;
            startAllPending = true;
            requestPermissions(missing.toArray(new String[0]), 1);
            return;
        }
        if (!watcher.running()) startWatching();
        BluetoothAdapter adapter = getSystemService(BluetoothManager.class).getAdapter();
        config.mask = 1 << Config.SPEAKER | 1 << Config.TORCH;
        if (Build.VERSION.SDK_INT >= 33 ? granted(Manifest.permission.NEARBY_WIFI_DEVICES)
                : granted(Manifest.permission.ACCESS_FINE_LOCATION)) config.mask |= 1 << Config.HOTSPOT;
        if (engine.plugged() != null) config.mask |= 1 << Config.COIL;
        if (engine.hasVibrator()) config.mask |= 1 << Config.VIBRATE;
        if (engine.nfc != null && engine.nfc.isEnabled()) config.mask |= 1 << Config.NFC;
        if (adapter != null && adapter.isEnabled() && granted(Manifest.permission.BLUETOOTH_ADVERTISE)) config.mask |= 1 << Config.BLUETOOTH;
        for (int i = 0; i < buttons.length; i++) paint(i);
        changedSettings();
    }

    private void changedSettings() {
        if (finder.running() || sweep.running() || hunting != null) return;
        engine.apply(config);
        lastOutputChange = SystemClock.elapsedRealtime();
        handler.removeCallbacks(timeUp);
        if (config.mask != 0 && runSec > 0) handler.postDelayed(timeUp, runSec * 1000L);
        keepScreenOn();
    }

    private void stopAll() {
        finder.cancel();
        sweep.cancel();
        handler.removeCallbacks(scanDone);
        hunting = null;
        handler.removeCallbacks(huntTick);
        shuffling = false;
        handler.removeCallbacks(shuffleTick);
        seeking = null;
        handler.removeCallbacks(seekTick);
        if (beeper != null) { beeper.release(); beeper = null; }
        handler.removeCallbacks(timeUp);
        if (config.mask != 0) lastOutputChange = SystemClock.elapsedRealtime();
        config.mask = 0;
        engine.stop();
        if (testing != null) { testing.verdict = null; testing = null; renderLog(); }
        for (int i = 0; i < buttons.length; i++) paint(i);
        allButton.setText("Start all");
        showStatus("");
        keepScreenOn();
    }

    private void keepScreenOn() {
        if (config.mask != 0 || watcher.running() || finder.running() || sweep.running() || hunting != null || seeking != null) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private boolean ready(int mode) {
        if (mode == Config.COIL && engine.plugged() == null) { showHowTo(); return false; }
        if (mode == Config.VIBRATE && !engine.hasVibrator()) { toast("No vibration motor found"); return false; }
        if (mode == Config.NFC) {
            if (engine.nfc == null) { toast("This phone has no NFC"); return false; }
            if (!engine.nfc.isEnabled()) {
                toast("Turn NFC on, then come back");
                startActivity(new Intent(Settings.ACTION_NFC_SETTINGS));
                return false;
            }
        }
        if (mode == Config.BLUETOOTH) {
            if (ask(Manifest.permission.BLUETOOTH_ADVERTISE)) return false;
            BluetoothAdapter adapter = getSystemService(BluetoothManager.class).getAdapter();
            if (adapter == null || !adapter.isEnabled()) { toast("Turn Bluetooth on first"); return false; }
        }
        if (mode == Config.HOTSPOT) {
            if (Build.VERSION.SDK_INT >= 33) return !ask(Manifest.permission.NEARBY_WIFI_DEVICES);
            return !ask(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        return true;
    }

    /** Requests anything missing. Returns true if it had to ask. */
    private boolean granted(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean ask(String... permissions) {
        for (String p : permissions) {
            if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(permissions, 1);
                return true;
            }
        }
        return false;
    }

    private void watch() {
        if (watcher.running()) {
            stopAll();
            watcher.stop();
            watchButton.setText("Start watching");
            keepScreenOn();
            return;
        }
        String[] wanted = {Manifest.permission.RECORD_AUDIO, Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
        if (!ask(wanted)) startWatching();
    }

    private void startWatching() {
        watcher.start();
        watchStarted = SystemClock.elapsedRealtime();
        watchButton.setText("Stop watching");
        keepScreenOn();
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (permissions.length == 0) return;
        if (startAllPending) { startAllPending = false; startAll(); return; }
        boolean watching = false;
        for (String p : permissions) watching |= p.equals(Manifest.permission.RECORD_AUDIO);
        if (watching) startWatching(); // watches with whatever was allowed
        else toast("Tap it again");
    }

    private void noticed(int signal, float from, float to) {
        finder.changed(signal);
        sweep.changed(signal);
        if (finder.running()) return;
        Config suspect = engine.recent(10000);
        Watcher.Signal g = watcher.signals.get(signal);
        String text = String.format(Locale.US, "%s  %s went %.2f → %.2f %s",
                new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()),
                g.name, from, to, g.unit);
        if (selfSensing(signal, suspect)) text += " (likely the phone sensing itself)";
        changes.add(0, new Change(signal, text, suspect));
        if (changes.size() > 100) changes.remove(changes.size() - 1);
        renderLog();
        save(text + " | running: " + suspect.describe());
    }

    private static boolean selfSensing(int signal, Config c) {
        if (signal == Watcher.MOVE || signal == Watcher.TURN) return c.has(Config.VIBRATE);
        if (signal == Watcher.SOUND) return c.has(Config.SPEAKER) || c.has(Config.VIBRATE);
        if (signal == Watcher.LIGHT) return c.has(Config.SCREEN) || c.has(Config.TORCH);
        return false;
    }

    /** A change only the person can notice. */
    private void happened() {
        if (finder.running()) { finder.changed(Finder.MANUAL); return; }
        Config suspect = engine.recent(10000);
        String text = new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + "  It happened (marked by you)";
        changes.add(0, new Change(Finder.MANUAL, text, suspect));
        if (changes.size() > 100) changes.remove(changes.size() - 1);
        renderLog();
        save(text + " | running: " + suspect.describe());
        toast(suspect.mask == 0 ? "Marked. Nothing was running" : "Marked: " + suspect.names());
    }

    private void chooseSeek() {
        if (watcher.found.isEmpty()) { toast("Nothing heard yet. Start watching"); return; }
        List<Watcher.Device> list = heard();
        // unfamiliar things first, since those are the likely lost ones
        list.sort((x, y) -> known.has(x) == known.has(y) ? y.strength - x.strength : known.has(x) ? 1 : -1);
        String[] rows = new String[list.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = row(list.get(i)) + (known.has(list.get(i)) ? "  •  known" : "");
        new AlertDialog.Builder(this).setTitle("Find which one?")
                .setItems(rows, (d, i) -> seek(list.get(i)))
                .show();
    }

    private void seek(Watcher.Device device) {
        stopAll();
        if (!watcher.running()) { toast("Start watching first"); return; }
        seeking = device;
        seekSmooth = seekThen = device.strength;
        seekHeard = device.lastSeen;
        seekCompared = SystemClock.elapsedRealtime();
        seekTrend = "walk slowly";
        try {
            beeper = new ToneGenerator(AudioManager.STREAM_MUSIC, 80);
        } catch (RuntimeException e) {
            toast("No beeper available; watch the screen");
        }
        allButton.setText("Stop all");
        seekTick.run();
        keepScreenOn();
    }

    /** Beeps faster as the chosen device gets stronger. */
    private final Runnable seekTick = new Runnable() {
        @Override public void run() {
            if (seeking == null) return;
            long now = SystemClock.elapsedRealtime();
            if (seeking.lastSeen != seekHeard) {
                seekHeard = seeking.lastSeen;
                seekSmooth += (seeking.strength - seekSmooth) * 0.35;
            }
            if (now - seekCompared > 3000) {
                double change = seekSmooth - seekThen;
                seekTrend = change > 3 ? "WARMER" : change < -3 ? "COLDER" : "about the same";
                seekThen = seekSmooth;
                seekCompared = now;
            }
            String name = seeking.name.isEmpty() ? "Unnamed " + seeking.address : seeking.name;
            boolean quiet = now - seeking.lastSeen > (seeking.kind.equals("Wi-Fi") ? 40000 : 8000);
            double closeness = Math.max(0, Math.min(1, (seekSmooth + 95) / 55));
            StringBuilder bars = new StringBuilder();
            for (int i = 0; i < 20; i++) bars.append(i < Math.round(closeness * 20) ? '█' : '░');
            status.setText("FINDING  •  " + name + "\n" + (quiet ? "Signal lost. Go back a little."
                    : bars + "\n" + Math.round(seekSmooth) + " dBm  •  " + seekTrend));
            status.setVisibility(View.VISIBLE);
            if (!quiet && beeper != null) beeper.startTone(ToneGenerator.TONE_PROP_BEEP, 60);
            handler.postDelayed(this, quiet ? 1000 : Math.round(1500 - 1350 * closeness));
        }
    };

    private void showPresets() {
        String[] names = new String[Preset.ALL.length];
        for (int i = 0; i < names.length; i++) names[i] = Preset.ALL[i].name;
        new AlertDialog.Builder(this).setTitle("Presets")
                .setItems(names, (d, i) -> usePreset(Preset.ALL[i]))
                .show();
    }

    private void usePreset(Preset preset) {
        stopAll();
        int wanted = preset.config.mask, got = 0;
        for (int i = 0; i < Config.NAMES.length; i++) {
            if ((wanted & (1 << i)) != 0 && ready(i)) got |= 1 << i;
        }
        if (got != 0) load(preset.config, got);
    }

    /** Moves the sliders to a preset, then starts it. */
    private void load(Config p, int mask) {
        onBar.setProgress((p.onMs - 20) / 10);
        offBar.setProgress((p.offMs - 20) / 10);
        hzBar.setProgress(position(p.hz));
        rightBar.setProgress(position(p.rightHz));
        strengthBar.setProgress(p.strength);
        config.onMs = p.onMs;
        config.offMs = p.offMs;
        config.hz = p.hz;
        config.rightHz = p.rightHz;
        config.stereo = p.stereo;
        config.color = p.color;
        stereoButton.setText(Config.STEREO[p.stereo]);
        colorButton.setText("Screen color: " + Config.COLORS[p.color]);
        config.mask = mask;
        for (int i = 0; i < buttons.length; i++) paint(i);
        changedSettings();
    }

    private static int position(double hz) {
        return (int) Math.round(1000 * Math.log(hz / 20) / Math.log(1000));
    }

    /** What could start right now without asking for anything. */
    private int available() {
        BluetoothAdapter adapter = getSystemService(BluetoothManager.class).getAdapter();
        int mask = 1 << Config.SPEAKER | 1 << Config.TORCH | 1 << Config.SCREEN;
        if (engine.plugged() != null) mask |= 1 << Config.COIL;
        if (engine.hasVibrator()) mask |= 1 << Config.VIBRATE;
        if (engine.nfc != null && engine.nfc.isEnabled()) mask |= 1 << Config.NFC;
        if (adapter != null && adapter.isEnabled() && granted(Manifest.permission.BLUETOOTH_ADVERTISE)) {
            mask |= 1 << Config.BLUETOOTH;
        }
        return mask;
    }

    private void startShuffle() {
        stopAll();
        shuffling = true;
        shuffleTick.run();
    }

    private final Runnable shuffleTick = new Runnable() {
        @Override public void run() {
            if (!shuffling) return;
            // screen presets are left out so the buttons stay reachable
            List<Preset> choices = new ArrayList<>();
            for (Preset p : Preset.ALL) {
                if (!p.config.has(Config.SCREEN) && (p.config.mask & available()) == p.config.mask) choices.add(p);
            }
            Preset next = choices.get(random.nextInt(choices.size()));
            load(next.config, next.config.mask);
            showStatus("SHUFFLE  •  " + next.name + "\nNew one every 20 seconds. Tap It happened if something answers.");
            handler.postDelayed(this, 20000);
        }
    };

    private void showStatus(String text) {
        status.setText(testing == null || text.isEmpty() ? text : "NOW TESTING\n" + testing.text + "\n\n" + text);
        status.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** Slow or environmental readings cannot be judged in a few seconds, and copies repeat another signal. */
    private boolean checkable(int signal) {
        if (signal >= Watcher.BLUETOOTH && signal <= Watcher.VOLTAGE) return false;
        String name = watcher.signals.get(signal).name;
        return !name.contains("(raw, uncorrected)") && !name.equals("linear_acceleration")
                && !name.contains("Light Strm");
    }

    /** Re-tests the oldest unchecked change, one signal at a time, while outputs are on. */
    private void autoNext() {
        if (!autoCheck || shuffling || hunting != null || !watcher.running() || finder.running() || sweep.running() || config.mask == 0) return;
        for (int i = changes.size() - 1; i >= 0; i--) {
            Change c = changes.get(i);
            if (c.verdict != null || c.signal < 0) continue; // "It happened" needs you, so it waits for a tap
            if (c.suspect.mask == 0) c.verdict = "nothing was running";
            else if (!checkable(c.signal)) c.verdict = "not auto-checked";
            else if (selfSensing(c.signal, c.suspect)) c.verdict = "phone sensing itself";
            else if (checked.containsKey(c.signal)) c.verdict = checked.get(c.signal);
            else if (!c.suspect.has(Config.COIL) || engine.plugged() != null) {
                testing = c;
                manualStart = false;
                c.verdict = "▶ testing now";
                handler.removeCallbacks(timeUp);
                finder.start(c.signal, c.suspect);
                keepScreenOn();
                renderLog();
                return;
            } else continue;
            renderLog();
        }
    }

    private void stopTest() {
        finder.cancel();
        if (testing != null) testing.verdict = null;
        testing = null;
        showStatus("");
        renderLog();
    }

    private void renderLog() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(8, changes.size()); i++) {
            Change c = changes.get(i);
            b.append(c.text).append("\n   → ").append(c.verdict == null ? "waiting" : c.verdict).append("\n");
        }
        lastChange.setText(b.toString());
    }

    private void startSweep() {
        if (!watcher.running()) { toast("Start watching first"); return; }
        if (config.mask == 0) { toast("Turn on the outputs to sweep first"); return; }
        finder.cancel();
        handler.removeCallbacks(timeUp);
        sweep.start(config);
        showStatus("Sweeping. Stop all ends it.");
        keepScreenOn();
    }

    private void showChanges() {
        if (changes.isEmpty()) { toast("No changes noticed yet"); return; }
        String[] rows = new String[changes.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = changes.get(i).text + "\n" + changes.get(i).suspect.names()
                + (changes.get(i).verdict == null ? "" : "\n" + changes.get(i).verdict);
        new AlertDialog.Builder(this)
                .setTitle("Tap one")
                .setItems(rows, (d, which) -> choose(changes.get(which)))
                .show();
    }

    private void choose(Change change) {
        new AlertDialog.Builder(this)
                .setTitle(change.text)
                .setItems(new String[]{"Repeat it over and over", "Test what causes it"}, (d, which) -> {
                    if (which == 0) hunt(change); else confirmFind(change);
                })
                .show();
    }

    /** Pulses the cause while you move things around. */
    private void hunt(Change change) {
        Config cause = confirmed.containsKey(change.signal) ? confirmed.get(change.signal) : change.suspect;
        if (cause.mask == 0) { toast("Nothing was running then"); return; }
        if (cause.has(Config.COIL) && engine.plugged() == null) { showHowTo(); return; }
        stopAll();
        hunting = change;
        huntCause = cause.copy();
        huntOn = false;
        huntLastOn = huntLastOff = "—";
        if (change.signal >= 0) {
            if (!watcher.running()) startWatching();
            meter = change.signal;
            graph.clear();
            showTab(1);
        }
        allButton.setText("Stop all");
        huntTick.run();
        keepScreenOn();
    }

    private final Runnable huntTick = new Runnable() {
        @Override public void run() {
            if (hunting == null) return;
            if (huntCount > 0) {
                String average = String.format(Locale.US, "%.2f", huntSum / huntCount);
                if (huntOn) huntLastOn = average; else huntLastOff = average;
            }
            huntSum = 0;
            huntCount = 0;
            huntOn = !huntOn;
            if (huntOn) engine.apply(huntCause); else engine.stop();
            handler.postDelayed(this, huntOn ? 5000 : 4000);
        }
    };

    private void huntSample() {
        StringBuilder b = new StringBuilder("REPEATING  •  ").append(huntOn ? "ON" : "off").append('\n')
                .append(huntCause.names());
        if (hunting.signal >= 0) {
            Watcher.Signal g = watcher.signals.get(hunting.signal);
            if (g.seen) {
                huntSum += g.value;
                huntCount++;
                b.append(String.format(Locale.US, "\n\n%s now: %.2f %s", g.name, g.value, g.unit))
                        .append("\nLast on: ").append(huntLastOn).append("     Last off: ").append(huntLastOff);
            }
        }
        status.setText(b.toString());
        status.setVisibility(View.VISIBLE);
    }

    private void confirmFind(Change change) {
        if (change.suspect.mask == 0) { toast("Nothing was running then"); return; }
        if (change.signal != Finder.MANUAL && !watcher.running()) { toast("Start watching first"); return; }
        if (change.suspect.has(Config.COIL) && engine.plugged() == null) { showHowTo(); return; }
        new AlertDialog.Builder(this)
                .setTitle("Find the cause")
                .setMessage(change.text + "\n\nSuspects: " + change.suspect.describe()
                        + "\n\nIt repeats them many times, mixed with blank runs. "
                        + (change.signal == Finder.MANUAL
                        ? "Tap It happened each time you notice it, or tap the screen while it is flashing. "
                        + "Each test takes about 3 minutes and the whole search can take 30 or more. "
                        : "Each test takes 2 minutes and the whole search can take 20 or more. ")
                        + "Leave the phone where it was and keep this screen open.")
                .setPositiveButton("Start", (d, w) -> {
                    stopAll();
                    testing = change;
                    manualStart = true;
                    finder.start(change.signal, change.suspect);
                    keepScreenOn();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void found(String report) {
        showStatus("");
        save(report);
        if (testing != null && !report.startsWith("Could not")) confirmed.put(testing.signal, finder.cause());
        if (testing != null && !manualStart) { // automatic: note the answer and carry on, no pop-up
            String answer = report.startsWith("Could not") ? "✗ did not repeat" : "✓ " + report.split("\n")[0];
            testing.verdict = answer;
            checked.put(testing.signal, answer);
            int confirmedSignal = testing.signal;
            testing = null;
            renderLog();
            changedSettings();
            if (!report.startsWith("Could not")) {
                newEffect(watcher.signals.get(confirmedSignal).name, report.split("\n")[0]);
            }
            return;
        }
        keepScreenOn();
        if (testing != null) { testing.verdict = report.split("\n")[0]; testing = null; renderLog(); }
        new AlertDialog.Builder(this).setTitle("Result").setMessage(report).setPositiveButton("OK", null).show();
    }

    private void showFlash(boolean on, int color, int strength) {
        if (strength < 0) {
            if (flash != null) { flash.dismiss(); flash = null; }
            return;
        }
        if (flash == null) {
            flash = new Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
            flashView = new View(this);
            // tap to stop; while you are the sensor, a tap marks it instead (Back still stops)
            flashView.setOnClickListener(v -> { if (finder.manual()) happened(); else stopAll(); });
            flash.setContentView(flashView);
            flash.setOnCancelListener(d -> stopAll());
            flash.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            flash.show();
        }
        int[] colors = {Color.WHITE, Color.RED, Color.GREEN, Color.BLUE};
        flashView.setBackgroundColor(on ? colors[color] : Color.BLACK);
        WindowManager.LayoutParams p = flash.getWindow().getAttributes();
        float brightness = Math.max(0.05f, strength / 100f);
        if (p.screenBrightness != brightness) {
            p.screenBrightness = brightness;
            flash.getWindow().setAttributes(p);
        }
    }

    private File log() { return new File(getFilesDir(), "log.txt"); }

    private void save(String line) {
        try (FileOutputStream out = new FileOutputStream(log(), true)) {
            out.write((new SimpleDateFormat("yyyy-MM-dd ", Locale.US).format(new Date()) + line + "\n")
                    .getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            toast("Could not save the log");
        }
    }

    private void confirmClear() {
        new AlertDialog.Builder(this)
                .setTitle("Clear log?")
                .setMessage("Erases the saved log, the change list, verdicts and devices heard.")
                .setPositiveButton("Clear", (d, w) -> clearAll())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void clearAll() {
        if (finder.running()) { stopTest(); changedSettings(); }
        if (log().exists() && !log().delete()) { toast("Could not clear the log"); return; }
        changes.clear();
        checked.clear();
        confirmed.clear();
        if (hunting != null) stopAll();
        watcher.found.clear();
        for (Watcher.Signal g : watcher.signals) g.changedAt = 0;
        renderLog();
        paintSignals();
        toast("Cleared");
    }

    private void shareLog() {
        if (!log().exists()) { toast("The log is empty"); return; }
        List<String> lines = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new FileReader(log()))) {
            for (String line; (line = in.readLine()) != null; ) {
                lines.add(line);
                if (lines.size() > 1500) lines.remove(0);
            }
        } catch (IOException e) {
            toast("Could not read the log");
            return;
        }
        share("Share log", String.join("\n", lines));
    }

    private void share(String title, String text) {
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(send, title));
    }

    private void showHowTo() {
        new AlertDialog.Builder(this)
                .setTitle("Make the coil")
                .setMessage("Parts\n"
                        + "• USB-C to 3.5 mm headphone adapter\n"
                        + "• 3.5 mm plug with screw terminals (or a cut headphone cable)\n"
                        + "• About 15 m of thin enameled wire (30 AWG)\n"
                        + "• One 33 ohm resistor, 1/4 watt\n"
                        + "• A bolt or nail, and tape\n\n"
                        + "Steps\n"
                        + "1. Wind about 200 turns around the bolt, leaving two long ends. Tape it down.\n"
                        + "2. Sand the coating off the last 1 cm of each end.\n"
                        + "3. Join one end to the resistor.\n"
                        + "4. Connect the free resistor leg to the plug's TIP terminal.\n"
                        + "5. Connect the other coil end to the SLEEVE (ground) terminal.\n"
                        + "6. Tape any bare metal so the two sides can't touch.\n"
                        + "7. Plug in, set media volume up, tap Home-made coil.\n\n"
                        + "Second coil: build another the same way, with its own resistor, from the plug's RING "
                        + "terminal to SLEEVE. That needs a 3-terminal plug.\n\n"
                        + "Test: hold a small magnet near the coil and feel or hear it buzz.\n\n"
                        + "Never connect the coil to a battery, charger or wall power while it is plugged into the phone.")
                .setPositiveButton("OK", null)
                .show();
    }

    private void paint(int mode) {
        boolean on = config.has(mode);
        if (allButton != null) allButton.setText(config.mask != 0 ? "Stop all" : "Start all");
        buttons[mode].setText(Config.NAMES[mode] + (on ? "\nON" : "\noff"));
        buttons[mode].setTextColor(on ? Look.CREAM : 0xFFC9D9D4);
        Look.press(this, buttons[mode], on ? Look.TEAL : Look.CARD, on ? Look.GOLD : 0x60D9B66F, on ? 3 : 1);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
