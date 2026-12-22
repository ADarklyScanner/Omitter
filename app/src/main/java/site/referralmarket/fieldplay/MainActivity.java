package site.referralmarket.fieldplay;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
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
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

public class MainActivity extends Activity {
    private static final class Change {
        final int signal; final String text; final Config suspect;
        Change(int signal, String text, Config suspect) { this.signal = signal; this.text = text; this.suspect = suspect; }
    }

    private final Config config = new Config(); // what the buttons and sliders ask for
    private final Button[] buttons = new Button[Config.NAMES.length];
    private final List<Change> changes = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Engine engine;
    private Watcher watcher;
    private Finder finder;
    private int runSec, meter = Watcher.MAGNETIC;
    private Button watchButton, meterButton;
    private TextView status, reading, lastChange;
    private Graph graph;
    private Dialog flash;
    private View flashView;

    private final Runnable timeUp = this::stopAll;

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            if (watcher.running() && watcher.seen[meter]) {
                graph.add(watcher.value[meter]);
                reading.setText(String.format(Locale.US, "%s: %.2f %s", Watcher.NAMES[meter],
                        watcher.value[meter], Watcher.UNITS[meter]));
            }
            handler.postDelayed(this, 100);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        engine = new Engine(this, this::showFlash, this::toast);
        watcher = new Watcher(this, this::noticed);
        finder = new Finder(engine, watcher, text -> status.setText(text), this::found);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        buildScreen();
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

    private void buildScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad * 2, pad, pad);

        for (int i = 0; i < Config.NAMES.length; i++) {
            final int mode = i;
            buttons[i] = button(root, "", () -> toggle(mode));
            paint(i);
        }

        status = text(root, "");
        slider(root, 198, 48, p -> config.onMs = 20 + p * 10, () -> "On: " + config.onMs + " ms");
        slider(root, 198, 48, p -> config.offMs = 20 + p * 10, () -> "Off: " + config.offMs + " ms");
        slider(root, 1000, 447, p -> config.hz = pitch(p), () -> "Pitch (speaker, left coil): " + Math.round(config.hz) + " Hz");
        slider(root, 1000, 506, p -> config.rightHz = pitch(p), () -> "Pitch (right coil): " + Math.round(config.rightHz) + " Hz");
        slider(root, 100, 40, p -> config.strength = p, () -> "Strength: " + config.strength + "%");
        slider(root, 120, 0, p -> runSec = p, () -> runSec == 0 ? "Run: until stopped" : "Run: " + runSec + " s");

        Button[] stereo = new Button[1], color = new Button[1];
        stereo[0] = button(root, Config.STEREO[0], () -> {
            config.stereo = (config.stereo + 1) % Config.STEREO.length;
            stereo[0].setText(Config.STEREO[config.stereo]);
            changedSettings();
        });
        color[0] = button(root, "Screen color: white", () -> {
            config.color = (config.color + 1) % Config.COLORS.length;
            color[0].setText("Screen color: " + Config.COLORS[config.color]);
            changedSettings();
        });
        button(root, "Stop all", this::stopAll);
        button(root, "Coil how-to", this::showHowTo);

        watchButton = button(root, "Start watching", this::watch);
        meterButton = button(root, "Graph: " + Watcher.NAMES[meter], () -> {
            meter = (meter + 1) % Watcher.NAMES.length;
            meterButton.setText("Graph: " + Watcher.NAMES[meter]);
            reading.setText("");
            graph.clear();
        });
        reading = text(root, "");
        graph = new Graph(this);
        root.addView(graph, new LinearLayout.LayoutParams(-1, pad * 7));
        slider(root, 30, 10, p -> watcher.sensitivity = Math.max(1, p) / 10f,
                () -> "Sensitivity: " + watcher.sensitivity);
        lastChange = text(root, "");
        button(root, "Changes / find the cause", this::showChanges);
        button(root, "Share log", this::shareLog);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    private static double pitch(int p) { return 20 * Math.pow(1000, p / 1000.0); }

    private Button button(LinearLayout root, String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setOnClickListener(v -> action.run());
        root.addView(b);
        return b;
    }

    private TextView text(LinearLayout root, String value) {
        TextView t = new TextView(this);
        t.setTextSize(16);
        t.setText(value);
        root.addView(t);
        return t;
    }

    private interface Label { String get(); }

    private void slider(LinearLayout root, int max, int start, IntConsumer apply, Label label) {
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
    }

    private void toggle(int mode) {
        if (finder.running()) { stopAll(); return; }
        if (!config.has(mode) && !ready(mode)) return;
        config.mask ^= 1 << mode;
        paint(mode);
        changedSettings();
    }

    private void changedSettings() {
        if (finder.running()) return;
        engine.apply(config);
        handler.removeCallbacks(timeUp);
        if (config.mask != 0 && runSec > 0) handler.postDelayed(timeUp, runSec * 1000L);
        keepScreenOn();
    }

    private void stopAll() {
        finder.cancel();
        handler.removeCallbacks(timeUp);
        config.mask = 0;
        engine.stop();
        for (int i = 0; i < buttons.length; i++) paint(i);
        status.setText("");
        keepScreenOn();
    }

    private void keepScreenOn() {
        if (config.mask != 0 || watcher.running() || finder.running()) {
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
                Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
        if (!ask(wanted)) startWatching();
    }

    private void startWatching() {
        watcher.start();
        watchButton.setText("Stop watching");
        keepScreenOn();
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (permissions.length == 0) return;
        boolean watching = false;
        for (String p : permissions) watching |= p.equals(Manifest.permission.RECORD_AUDIO);
        if (watching) startWatching(); // watches with whatever was allowed
        else toast("Tap it again");
    }

    private void noticed(int signal, float from, float to) {
        finder.changed(signal);
        if (finder.running()) return;
        Config suspect = engine.recent(10000);
        String text = String.format(Locale.US, "%s  %s went %.2f → %.2f %s",
                new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()),
                Watcher.NAMES[signal], from, to, Watcher.UNITS[signal]);
        if (selfSensing(signal, suspect)) text += " (likely the phone sensing itself)";
        changes.add(0, new Change(signal, text, suspect));
        if (changes.size() > 100) changes.remove(changes.size() - 1);
        lastChange.setText(text + "\nRunning: " + suspect.names());
        save(text + " | running: " + suspect.describe());
    }

    private static boolean selfSensing(int signal, Config c) {
        if (signal == Watcher.MOVE || signal == Watcher.TURN) return c.has(Config.VIBRATE);
        if (signal == Watcher.SOUND) return c.has(Config.SPEAKER) || c.has(Config.VIBRATE);
        if (signal == Watcher.LIGHT) return c.has(Config.SCREEN) || c.has(Config.TORCH);
        if (signal == Watcher.BLUETOOTH || signal == Watcher.WIFI) return c.has(Config.HOTSPOT);
        return false;
    }

    private void showChanges() {
        if (changes.isEmpty()) { toast("No changes noticed yet"); return; }
        String[] rows = new String[changes.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = changes.get(i).text + "\n" + changes.get(i).suspect.names();
        new AlertDialog.Builder(this)
                .setTitle("Tap one to find the cause")
                .setItems(rows, (d, which) -> confirmFind(changes.get(which)))
                .show();
    }

    private void confirmFind(Change change) {
        if (change.suspect.mask == 0) { toast("Nothing was running then"); return; }
        if (!watcher.running()) { toast("Start watching first"); return; }
        if (change.suspect.has(Config.COIL) && engine.plugged() == null) { showHowTo(); return; }
        new AlertDialog.Builder(this)
                .setTitle("Find the cause")
                .setMessage(change.text + "\n\nSuspects: " + change.suspect.describe()
                        + "\n\nIt repeats them many times, mixed with blank runs. Each test takes 2 minutes and "
                        + "the whole search can take 20 or more. Leave the phone where it was and keep this screen open.")
                .setPositiveButton("Start", (d, w) -> {
                    stopAll();
                    finder.start(change.signal, change.suspect);
                    keepScreenOn();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void found(String report) {
        status.setText("");
        save(report);
        keepScreenOn();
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
            flashView.setOnClickListener(v -> stopAll()); // tap the screen to stop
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

    private void shareLog() {
        if (!log().exists()) { toast("The log is empty"); return; }
        List<String> lines = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new FileReader(log()))) {
            for (String line; (line = in.readLine()) != null; ) {
                lines.add(line);
                if (lines.size() > 500) lines.remove(0);
            }
        } catch (IOException e) {
            toast("Could not read the log");
            return;
        }
        Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, String.join("\n", lines));
        startActivity(Intent.createChooser(send, "Share log"));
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
        buttons[mode].setText(Config.NAMES[mode] + (config.has(mode) ? ": ON" : ""));
        buttons[mode].setTextColor(config.has(mode) ? Color.GREEN : Color.WHITE);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
