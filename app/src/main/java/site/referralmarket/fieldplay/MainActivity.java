package site.referralmarket.fieldplay;

import android.Manifest;
import android.app.Activity;
import android.widget.ImageView;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.GradientDrawable;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.content.ActivityNotFoundException;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.StatusBarManager;
import android.content.ClipData;
import android.content.ComponentName;
import android.graphics.drawable.Icon;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.IntentFilter;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.net.Uri;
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
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import site.referralmarket.liminalmap.Pairing;
import site.referralmarket.liminalmap.Tags;
import site.referralmarket.liminalmap.Walks;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.Random;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

public class MainActivity extends Activity implements Walks.Home {
    private final Config config = new Config(); // what the buttons and sliders ask for
    private final Button[] buttons = new Button[Config.NAMES.length];
    private final List<Change> changes = new ArrayList<>();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Engine engine;
    private Watcher watcher;
    private Finder finder;
    private Sweep sweep;
    private int runSec, meter = Watcher.MAGNETIC;
    private static final int CLOSE_BY = -55; // dBm
    private final Tally tally = new Tally(); // one line of readings a minute
    private int newBluetooth, newWifi;
    private Button watchButton, allButton, devicesButton, suggestButton, watchedButton, doubtButton, markButton, bandButton, radioButton;
    private Switch cameraSwitch, pictureSwitch;
    private LogStore log;
    private History history;
    private DeviceScreens devices;
    private Clips clips;
    private Recorder recorder;
    private SoundPicture soundPicture;
    private TextView loudest;
    private Timeline timeline;
    private CameraEye eye;
    private Radio radio;
    private ImageView preview;
    private LinearLayout radioBox;
    private TextView running;
    private boolean keep, thrifting, tooHot;
    private boolean leaving; // for another app that comes straight back, so nothing stops
    private boolean replaced; // what is in memory is out of date and must not be saved
    private boolean inside, shown; // gone to the map, which is still this app; and whether this screen is showing
    private long lastTouch;
    private Config thriftConfig;
    private String thriftName = "", notAllowed = "";
    private int thriftStep;
    private TextView summary;
    private boolean showAll, asked, startAllPending, scanPending, scanning, manualStart, autoCheck = true;
    private int wantedOutput = -1; // these three wait for a permission
    private Preset wantedPreset;
    private boolean picturePending;
    private int sessionChanges;
    private String latest = "";
    private LinearLayout statusBox, changeRows;
    private ProgressBar progress;
    private static final int SCAN_MS = 45000, EXPORT = 6, IMPORT = 7;
    private static final String[] SENSES = {Manifest.permission.RECORD_AUDIO, Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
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
    private String huntLastOn = "-", huntLastOff = "-";
    private final Map<String, String> checked = new HashMap<>();
    private final TextView[] tells = new TextView[4];
    private TextView[] tiles;
    private long lastOutputChange, watchStarted;
    private TextView status, reading;
    private Graph graph;
    private Dialog flash;
    private View flashView;

    private final Runnable timeUp = this::stopAll;

    private boolean startedForWalk; // watching was turned on by a map walk, so it ends with it
    private final Map<String, Float> mapped = new HashMap<>(); // what the map was last told each reading was

    private boolean held, quieted; // during a walk: the outputs are waiting for you to stand still; the map is resting for them
    private long stirredAt;

    /** Walking maps, standing still puts out. Looked at ten times a second while a walk is on. */
    private void takeTurns() {
        long now = SystemClock.elapsedRealtime();
        if (Walks.stirring()) stirredAt = now;
        boolean wait = now - stirredAt < 3000 || watcher.motion.going(now); // a ride is not standing still
        if (wait != held) {
            held = wait;
            if (config.mask != 0) {
                if (held) engine.stop(); else engine.apply(config);
                lastOutputChange = now;
            }
        }
        boolean running = config.mask != 0 && !held;
        if (running != quieted) {
            quieted = running;
            Walks.quiet(running);
        }
    }

    @Override public String walkBegan() {
        if (finder.running() || sweep.running() || hunting != null || thrifting || seeking != null) stopTests(true); // tests need the phone to themselves
        held = true;
        quieted = false;
        stirredAt = SystemClock.elapsedRealtime();
        if (config.mask != 0) {
            engine.stop();
            toast("Your outputs come on when you stand still");
        }
        eye.stop(); // and it has the camera
        mapped.clear();
        if (!watcher.running()) {
            startWatching();
            startedForWalk = true;
        }
        timeline.add(Timeline.INFO, 0, "Map walk started");
        paintStart();
        return timeline.name();
    }

    @Override public void walkEnded() {
        timeline.add(Timeline.INFO, 0, "Map walk ended");
        if (held && config.mask != 0) engine.apply(config); // no longer walking, so no longer waiting
        held = quieted = false;
        if (startedForWalk && config.mask == 0) stopEverything();
        startedForWalk = false;
        handler.post(this::paintStart); // the walk is over by then
    }

    /** One start: the walk and the watching together. */
    private void record() {
        openMap(new Intent().putExtra("start", true));
    }

    private void paintStart() {
        if (watchButton == null) return;
        String says = Walks.walking() ? "Stop" : watcher.running() ? "Stop watching" : "Start";
        put(watchButton, says);
    }

    private void startOrStop() {
        if (Walks.walking()) openMap(new Intent().setAction(Walks.STOP));
        else if (watcher.running()) stopEverything();
        else record();
    }

    /** The readings that have moved since the map was last told, so they can be kept with the walk. */
    private String readings() {
        StringBuilder b = new StringBuilder();
        for (Watcher.Signal g : watcher.signals) {
            if (!g.seen) continue;
            Float before = mapped.get(g.name);
            if (before != null && Math.abs(g.value - before) <= Math.max(g.floor / 4, Math.abs(before) * 0.05f)) continue;
            mapped.put(g.name, g.value);
            b.append(b.length() == 0 ? "" : "\t").append(g.name.replace('=', ' ').replace('\t', ' ')).append('=')
                    .append(String.format(Locale.US, "%.2f", g.value));
        }
        return b.toString();
    }

    /** Once a second: the readings, to be kept as one middle value a minute. */
    private void gather() {
        float[] values = new float[watcher.signals.size()];
        for (int i = 0; i < values.length; i++) values[i] = watcher.signals.get(i).seen ? watcher.signals.get(i).value : Float.NaN;
        long now = SystemClock.elapsedRealtime();
        String did = watcher.motion.riding(now) ? Tally.RIDING
                : Walks.walking() && Walks.moving() || watcher.motion.walking(now) ? Tally.WALKING
                : handled() ? Tally.MOVED : Tally.STILL;
        String line = tally.add(System.currentTimeMillis(), values, did);
        if (line != null) keepMinute(line);
    }

    /** Turned in the last few seconds, and not just its own motor shaking it. */
    private boolean handled() {
        return SystemClock.elapsedRealtime() - watcher.turnedAt < 3000 && !engine.recent(3000).has(Config.VIBRATE);
    }

    private void keepMinute(String line) {
        String session = timeline.name();
        if (session == null) return;
        File file = Shelf.minutes(getFilesDir(), session);
        if (!file.exists()) {
            List<String> names = new ArrayList<>();
            for (Watcher.Signal g : watcher.signals) names.add(g.unit.isEmpty() ? g.name : g.name + " (" + g.unit + ")");
            Shelf.append(file, Tally.header(names));
        }
        Shelf.append(file, line);
        if (newBluetooth + newWifi > 0) {
            String many = "New in the last minute: " + newBluetooth + " Bluetooth and " + newWifi + " Wi-Fi";
            timeline.add(Timeline.DEVICE, 0, many);
            save(LogStore.time() + "  " + many);
            newBluetooth = newWifi = 0;
        }
        keepDevices(session);
    }

    /** What else is worth knowing of a device: its channel, and your name for it. */
    private String about(Watcher.Device d) {
        String channel = Rules.channel(d.mhz), label = Tags.label(this, d.kind, d.address, d.name);
        return (channel.isEmpty() ? "" : ", " + channel)
                + (label.isEmpty() ? "" : ", yours: " + label.replace('\t', ' ').replace('\n', ' '));
    }

    /** Each device once, with its strongest signal and when it was first and last heard. */
    private void keepDevices(String session) {
        if (watcher.found.isEmpty()) return;
        long wall = System.currentTimeMillis() - SystemClock.elapsedRealtime();
        StringBuilder all = new StringBuilder();
        for (Watcher.Device d : watcher.found.values()) {
            all.append("Heard ").append(d.kind).append(": ")
                    .append(d.name.isEmpty() ? "Unnamed" : d.name.replace('\t', ' ').replace('\n', ' '))
                    .append(' ').append(d.address).append(" (").append(d.best).append(" dBm)").append(about(d)).append('\t')
                    .append(wall + d.firstSeen).append('\t').append(wall + d.lastSeen).append('\t').append(d.times).append('\n');
        }
        Shelf.write(Shelf.devices(getFilesDir(), session), all.toString());
    }

    /** The newest recording boiled down, with the earlier ones a tap away. */
    private void showStory() {
        List<Saved.Record> records = Saved.all(this);
        if (records.isEmpty()) { toast("Nothing recorded yet"); return; }
        String last = tally.end(); // the part of a minute that hasn't been written yet
        if (last != null) keepMinute(last);
        if (watcher.running()) keepBeats(true);
        Saved.Record newest = records.get(0); // this phone's own, if it has one
        for (Saved.Record r : records) if (!Saved.theirs(this, r.file)) { newest = r; break; }
        Saved.open(this, newest);
    }

    private final Runnable refresh = new Runnable() {
        private int turn;
        @Override public void run() {
            if (watcher.running() && watcher.signals.get(meter).seen) {
                Watcher.Signal g = watcher.signals.get(meter);
                graph.add(g.value);
                if (turn % 10 == 0) put(reading, g.name + ": " + Rules.number(g.value) + " " + g.unit);
            }
            if (watcher.running()) recorder.tick();
            if (watcher.running()) listenForBeat();
            if (watcher.running() && turn % 3000 == 2999) keepBeats(false);
            if (watcher.running() && turn % 10 == 0) gather();
            if (hunting != null) huntSample();
            if (turn % 10 == 0) { paintExtras(); updateService(); }
            if (turn % 300 == 299) saveHistory();
            if (watcher.running() && turn % 300 == 150) {
                long now = SystemClock.elapsedRealtime();
                sampleDevices(now);
            }
            if (turn % 10 == 0) { guardTests(); autoNext(); }
            if (Walks.walking()) takeTurns();
            if (turn % 10 == 0 && watcher.running() && Walks.walking() && !quieted) {
                String said = readings();
                if (!said.isEmpty()) Walks.readings(said);
            }
            if (turn % 10 == 0) { paintSignals(); paintLoudest(); } // once a second is as fast as anyone can read
            if (turn++ % 5 == 0) paintTells();
            handler.postDelayed(this, 100);
        }
    };

    private final Rhythm beat = new Rhythm();
    private final Set<String> beatsKept = new HashSet<>();

    /** While something pulses, every reading is watched for keeping time with it. */
    private void listenForBeat() {
        long period = engine.period();
        boolean checking = sweep.checking();
        if (period == 0 || !checking && (finder.running() || sweep.running() || hunting != null)) return;
        long since = engine.since();
        String outputs = engine.current().names();
        for (int i = 0; i < watcher.signals.size(); i++) {
            Watcher.Signal g = watcher.signals.get(i);
            if (!g.seen || !g.off.isEmpty()) continue;
            float value = i == Watcher.MOVE || i == Watcher.TURN ? g.swung() : g.value; // a buzz shows in the shaking
            if (checking) sweep.sample(g, period, since, value);
            else beat.add(g.name, g.unit, g.floor, outputs, period, since, value);
        }
    }

    /** Puts what kept time on the record. all: again with the latest figures, otherwise only what is new. */
    private void keepBeats(boolean all) {
        for (Rhythm.Found f : beat.found()) {
            if (beatsKept.add(f.outputs + "|" + f.reading) || all) timeline.add(Timeline.INFO, 0, f.line());
        }
    }

    /** Each output alone, to learn which of this phone's own readings it moves. */
    private void checkPhone() {
        if (Walks.walking()) { toast("Stop the walk first"); return; }
        new AlertDialog.Builder(this)
                .setTitle("Check this phone")
                .setMessage("Runs each output alone and notes which of the phone's own readings it moves, so they are not "
                        + "taken for something in the room. Put the phone on a table and leave it. About 4 minutes.")
                .setPositiveButton("Start", (d, w) -> {
                    if (!watcher.running()) startWatching();
                    if (riding()) return;
                    stopAll();
                    sweep.check(mode -> {
                        if (mode == Config.COIL) return engine.plugged() != null;
                        if (mode == Config.VIBRATE) return engine.hasVibrator();
                        if (mode == Config.TORCH) return !eye.running()
                                && getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH);
                        if (mode == Config.HOTSPOT) return granted(Build.VERSION.SDK_INT >= 33
                                ? Manifest.permission.NEARBY_WIFI_DEVICES : Manifest.permission.ACCESS_FINE_LOCATION);
                        return true;
                    }, this::checked);
                    keepScreenOn();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void checked(Map<Integer, Set<String>> moves) {
        boolean noHotspot = engine.hotspotFailed();
        stopAll();
        SharedPreferences kept = getSharedPreferences("self", MODE_PRIVATE);
        Map<String, Integer> found = new HashMap<>(Rules.measured);
        StringBuilder report = new StringBuilder();
        for (Map.Entry<Integer, Set<String>> e : moves.entrySet()) {
            int bit = 1 << e.getKey();
            for (Map.Entry<String, Integer> was : found.entrySet()) was.setValue(was.getValue() & ~bit);
            for (String reading : e.getValue()) found.put(reading, (found.containsKey(reading) ? found.get(reading) : 0) | bit);
            report.append(Config.NAMES[e.getKey()]).append(": ")
                    .append(e.getValue().isEmpty() ? "moves no reading here" : "moves " + String.join(", ", e.getValue()));
            if (e.getKey() == Config.HOTSPOT && noHotspot) report.append(" (it would not start)");
            if ((e.getKey() == Config.SPEAKER) && !e.getValue().contains("Sound level")
                    && granted(Manifest.permission.RECORD_AUDIO)) report.append(". The microphone did not hear it, check the volume");
            if (e.getKey() == Config.VIBRATE && !e.getValue().contains("Movement")) report.append(". The motion sensor did not feel it");
            report.append('\n');
        }
        SharedPreferences.Editor edit = kept.edit().clear();
        for (Map.Entry<String, Integer> e : found.entrySet()) if (e.getValue() != 0) edit.putInt(e.getKey(), e.getValue());
        edit.apply();
        Rules.measured.clear();
        Rules.measured.putAll(found);
        String said = report.toString().trim();
        save("Checked this phone\n" + said);
        timeline.add(Timeline.INFO, 0, "Checked this phone. " + said.replace("\n", "; "));
        keepScreenOn();
        new AlertDialog.Builder(this).setTitle("This phone").setMessage(said.isEmpty() ? "Nothing could be tried." : said)
                .setPositiveButton("OK", null).show();
    }

    private static void put(TextView view, String text) {
        if (!text.contentEquals(view.getText())) view.setText(text);
    }

    /** Whatever cannot be read at the moment, so that a missing number is not mistaken for a steady one. */
    private String offNotes() {
        String wifi = watcher.signals.get(Watcher.WIFI).off, bluetooth = watcher.signals.get(Watcher.BLUETOOTH).off;
        return (wifi.isEmpty() ? "" : "\n" + wifi) + (bluetooth.isEmpty() ? "" : "\n" + bluetooth);
    }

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
            put(tiles[i], g.name + "   " + (live ? Rules.number(g.value) + " " + g.unit : g.off.isEmpty() ? "no reading" : g.off));
            Integer old = (Integer) tiles[i].getTag();
            int key = color + (i == meter ? 1 : 0);
            if (old == null || old != key) {
                tiles[i].setTag(key);
                Look.press(this, tiles[i], color == Look.RED ? 0xE65A1F1F : Look.CARD, i == meter ? Look.GOLD : color, i == meter || color != Look.GREY ? 1.5f : 0);
            }
        }
        put(summary, watcher.running() ? changed + " changed, " + steady + " steady"
                + (watcher.motion.going(now) ? "\nRiding. Tests wait until you stop" : "")
                + (watcher.magnetClose() ? "\nA magnet is close. Magnetic readings are off until it is moved away" : "")
                + offNotes()
                + (notAllowed.isEmpty() ? "" : "\nNot allowed: " + notAllowed) : "Not watching");
        put(devicesButton, "Devices heard: " + watcher.found.size());
        int yours = devices.suggested().size();
        suggestButton.setVisibility(yours > 0 ? View.VISIBLE : View.GONE);
        int followed = history.tail().watched.size(), worth = 0;
        for (Tail.Watched w : history.tail().watched.values()) if (history.tail().concerning(w)) worth++;
        watchedButton.setVisibility(followed > 0 ? View.VISIBLE : View.GONE);
        if (followed > 0) put(watchedButton, "Watched closely: " + followed + (worth > 0 ? ", " + worth + " worth a look" : ""));
        int wrong = devices.doubtful().size();
        doubtButton.setVisibility(wrong > 0 ? View.VISIBLE : View.GONE);
        if (wrong > 0) put(doubtButton, wrong == 1 ? "1 mark may be wrong" : wrong + " marks may be wrong");
        if (yours > 0) put(suggestButton, yours == 1 ? "1 goes where you go. Yours?" : yours + " go where you go. Yours?");
    }

    /** Things that come and go: what is running, and hardware that is plugged in. */
    private void paintExtras() {
        Config live = engine.current();
        paintStart();
        String now = finder.running() || sweep.running() || hunting != null ? "" : live.mask == 0 && config.mask == 0 ? "" : (held && Walks.walking() ? "Waiting for you to stand still: " : "Running: ") + config.names()
                + (config.has(Config.HOTSPOT) && engine.hotspotFailed() ? " (the hotspot would not start)" : "");
        paintAll();
        put(running, now);
        running.setVisibility(now.isEmpty() ? View.GONE : View.VISIBLE);

        int coil = engine.plugged() != null || config.has(Config.COIL) ? View.VISIBLE : View.GONE;
        buttons[Config.COIL].setVisibility(coil);
        stereoButton.setVisibility(coil);
        rightBar.setVisibility(coil);
        ((View) rightBar.getTag()).setVisibility(coil);
        radioBox.setVisibility(radio.running() || Radio.plugged(this) ? View.VISIBLE : View.GONE);
        put(radioButton, radio.running() ? "Stop radio" : "Listen for remotes");
        put(bandButton, "Band: " + radio.label());
        if (cameraSwitch.isChecked() != eye.running()) cameraSwitch.setChecked(eye.running());
        preview.setVisibility(eye.running() ? View.VISIBLE : View.GONE);
        engine.cameraBusy = eye.running() || Walks.camera();
    }

    private void sampleDevices(long now) {
        for (String name : history.where(watcher.found.values(), now, watcher.motion.going(now), watcher.here())) {
            String said = "Watched device somewhere new: " + name;
            watcher.news.accept(said);
            toast(said);
        }
    }

    private void saveHistory() {
        if (replaced) return;
        for (Watcher.Device d : watcher.found.values()) history.heard(d);
        history.save();
    }

    /** Listens afresh, then lists whatever is not known. */
    private void fullScan() {
        List<String> missing = Compat.missing(this, SENSES);
        if (!missing.isEmpty() && !asked) {
            asked = true;
            scanPending = true;
            requestPermissions(missing.toArray(new String[0]), 5);
            return;
        }
        stopAll();
        watcher.stop();
        startWatching();
        scanning = true;
        handler.postDelayed(scanDone, SCAN_MS);
        showStatus("Full scan, about " + SCAN_MS / 1000 + " s");
    }

    private final Runnable scanDone = this::showNew;

    private void showNew() {
        scanning = false;
        showStatus("");
        devices.showNew();
    }

    private void newEffect(String effect, String answer) {
        if (known.hasEffect(effect)) return;
        new AlertDialog.Builder(this)
                .setTitle(effect + " reacts")
                .setMessage(answer)
                .setPositiveButton("Close", null)
                .setNeutralButton("Stop telling me", (d, w) -> { known.addEffect(effect); known.save(); })
                .show();
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (ScanTile.SCAN.equals(intent.getAction())) { showTab(3); fullScan(); }
        if (KeepService.STOP.equals(intent.getAction())) stopEverything();
        int tab = intent.getIntExtra("tab", 0);
        if (tab > 0) openTab(tab);
    }

    /** Back from any of these goes to the map, which is underneath the lot. */
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        openMap(new Intent());
    }

    /** The phone's own tells. Red means wait. */
    private void paintTells() {
        long now = SystemClock.elapsedRealtime();

        Intent battery = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        float temp = battery == null ? 0 : battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f;
        int level = battery == null ? 100 : battery.getIntExtra(BatteryManager.EXTRA_LEVEL, 100);
        int thermal = Build.VERSION.SDK_INT >= 29 ? getSystemService(PowerManager.class).getCurrentThermalStatus() : 0;
        int heat = temp >= 42 || thermal >= PowerManager.THERMAL_STATUS_MODERATE ? Look.RED
                : temp >= 38 || thermal == PowerManager.THERMAL_STATUS_LIGHT ? Look.AMBER : Look.GREEN;
        tell(0, Math.round(temp) + "°C", heat);
        boolean busy = config.mask != 0 || finder.running() || sweep.running() || hunting != null;
        if (heat == Look.RED && busy) {
            stopAll();
            tooHot = true;
            showStatus("Too hot, " + Math.round(temp) + "°C. Everything is off until it cools down");
            timeline.add(Timeline.INFO, 0, "Too hot (" + temp + "°C), outputs stopped");
            save(LogStore.time() + "  Too hot, outputs stopped (" + temp + "°C, heat level " + thermal + ")");
        } else if (heat != Look.RED && tooHot) {
            tooHot = false;
            showStatus("");
        }
        tell(1, level + "%", level <= 15 ? Look.RED : level <= 30 ? Look.AMBER : Look.GREEN);

        // Settled: a few quiet seconds since the outputs or any signal last changed
        long wait = 0;
        if (watcher.running()) {
            long latest = lastOutputChange;
            // only outputs and handling count, so high sensitivity cannot hold this red forever
            latest = Math.max(latest, watcher.signals.get(Watcher.MOVE).changedAt);
            latest = Math.max(latest, watcher.signals.get(Watcher.TURN).changedAt);
            wait = Math.max(latest + 8000 - now, watchStarted + 10000 - now);
        }
        if (wait > 0) tell(2, "Settling " + (wait + 999) / 1000 + " s", Look.RED);
        else tell(2, "Settled", Look.GREEN);
        tells[2].setVisibility(watcher.running() ? View.VISIBLE : View.GONE);

        int worst = heat == Look.RED || (watcher.running() && wait > 0) ? Look.RED
                : heat == Look.AMBER || level <= 15 ? Look.AMBER : Look.GREEN;
        tell(3, worst == Look.RED ? "Wait" : worst == Look.AMBER ? "Easy" : "Go", worst);
        tells[3].setVisibility(watcher.running() || worst != Look.GREEN ? View.VISIBLE : View.GONE);
    }

    private void tell(int i, String text, int color) {
        put(tells[i], text);
        if (Integer.valueOf(color).equals(tells[i].getTag())) return;
        tells[i].setTag(color);
        tells[i].setBackground(Look.box(this, (color & 0x00FFFFFF) | 0x66000000, 0, 0));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        log = new LogStore(this);
        log.watchForCrashes(version());
        boolean crashed = log.collectCrash();
        history = new History(this);
        Rules.measured.clear();
        for (Map.Entry<String, ?> e : getSharedPreferences("self", MODE_PRIVATE).getAll().entrySet()) {
            if (e.getValue() instanceof Integer) Rules.measured.put(e.getKey(), (Integer) e.getValue());
        }
        clips = new Clips(this);
        timeline = new Timeline(this);
        keep = settings().getBoolean("keep", false);
        autoCheck = settings().getBoolean("auto", true);
        engine = new Engine(this, this::showFlash, text -> {
            save(LogStore.time() + "  Problem: " + text);
            timeline.add(Timeline.INFO, 0, "Problem: " + text);
            toast(text);
        });
        watcher = new Watcher(this, this::noticed);
        watcher.clips = clips;
        watcher.buzzing = () -> engine.recent(500).has(Config.VIBRATE);
        engine.started = name -> {
            if (Pairing.current != null) Pairing.current.hotspot(name);
            timeline.add(Timeline.INFO, 0, "Hotspot started");
        };
        watcher.news = text -> {
            timeline.add(Timeline.INFO, 0, text);
            save(LogStore.time() + "  " + text);
        };
        recorder = new Recorder(this, watcher);
        engine.changed = c -> timeline.output(c, finder.running() || sweep.running() || hunting != null);
        watcher.arrival = d -> {
            history.heard(d);
            String note = history.note(d);
            if (d.kind.equals("Wi-Fi")) newWifi++; else newBluetooth++;
            // in a busy place there are thousands, so only a named one close by gets a line of its own
            boolean yours = !Tags.label(this, d.kind, d.address, d.name).isEmpty();
            if (!yours && (d.name.isEmpty() || d.strength < CLOSE_BY)) return;
            String heard = "Heard " + d.kind + ": " + (d.name.isEmpty() ? "Unnamed" : d.name) + " " + d.address + " (" + d.strength + " dBm)"
                    + about(d);
            save(LogStore.time() + "  " + heard + " " + note);
            timeline.add(Timeline.DEVICE, 0, heard + ", " + note);
        };
        eye = new CameraEye(this, new CameraEye.Listener() {
            @Override public void seen(float change, Bitmap picture) {
                preview.setImageBitmap(picture);
                watcher.external(watcher.camera, change);
            }
            @Override public void failed(String why) { toast(why); }
            @Override public void dark() {
                if (!isFinishing() && !isDestroyed()) new AlertDialog.Builder(MainActivity.this).setTitle("The camera can't see")
                        .setMessage("Is a cover still on it, or is it too dark?").setPositiveButton("OK", null).show();
            }
        });
        radio = new Radio(new Radio.Listener() {
            @Override public void level(float db) { watcher.external(watcher.radio, db); }
            @Override public void stopped(String why) { toast(why); }
        });
        finder = new Finder(engine, watcher, this::showStatus, this::found,
                text -> timeline.add(Timeline.TEST, 0, text));
        sweep = new Sweep(engine, watcher, this::showStatus, report -> { stopAll(); found(report); });
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        known = new Known(this);
        devices = new DeviceScreens(this, watcher, known, history, this::seek);
        buildScreen();
        for (Change c : Change.load(this, "changes.tsv", watcher.signals)) {
            if (c.verdict == null && c.signal >= 0) c.verdict = "not tested";
            if (Rules.LIKELY_ITSELF.equals(c.verdict)) c.verdict += ", not tested";
            changes.add(c);
        }
        renderLog();
        if (crashed) toast("It crashed last time. The log has the details");
        boolean asked = ScanTile.SCAN.equals(getIntent().getAction()) || KeepService.STOP.equals(getIntent().getAction());
        if (ScanTile.SCAN.equals(getIntent().getAction())) {
            showTab(3);
            setIntent(new Intent(this, MainActivity.class)); // do not scan again if the screen is rebuilt
            handler.post(this::fullScan);
        }
        getSystemService(AudioManager.class).registerAudioDeviceCallback(new AudioDeviceCallback() {
            @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
                if (engine.plugged() == null && (config.has(Config.COIL) || finder.running())) stopAll();
            }
        }, handler);
        Walks.home = this;
        refresh.run();
        beenToMap = state != null && state.getBoolean("opened");
        // the map is where the app starts; if the screen is rebuilt before it got there, ask again
        if (!beenToMap && !asked) handler.post(() -> openMap(new Intent()));
    }

    private SharedPreferences settings() { return getSharedPreferences("app", MODE_PRIVATE); }

    @Override protected void onStart() {
        super.onStart();
        shown = true;
        inside = false;
    }

    /** The map screen went out of sight. If this one isn't what took its place, the app has been left. */
    @Override public void mapLeft() {
        handler.postDelayed(() -> { if (inside && !shown && !keep && !Walks.walking()) stopEverything(); }, 700);
    }

    private boolean beenToMap; // the map has been opened at least once

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("opened", beenToMap);
    }

    private void openMap(Intent map) {
        inside = beenToMap = true;
        startActivity(map.setClass(this, site.referralmarket.liminalmap.MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP));
    }

    @Override protected void onStop() {
        saveHistory();
        if (!replaced) settings().edit().putInt("sensitivity", Math.round(watcher.sensitivity * 10)).apply();
        if (!leaving) {
            eye.stop(); // Android does not allow the camera from behind
            if (!keep && !inside && !Walks.walking()) stopEverything();
        }
        shown = false;
        super.onStop();
    }

    @Override protected void onDestroy() {
        if (Walks.home == this) Walks.home = null;
        stopEverything();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void stopEverything() {
        stopAll();
        eye.stop();
        radio.stop();
        recorder.flush();
        String last = tally.end();
        if (last != null) keepMinute(last);
        if (watcher.running()) keepBeats(true);
        timeline.end();
        watcher.stop();
        startedForWalk = false;
        paintStart();
        keepScreenOn();
    }

    private String version() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "?";
        }
    }

    private static final String[] TABS = {"Map", "Make", "Watch", "Devices", "More"}; // the map is the first of them, on its own screen
    private final Button[] tabButtons = new Button[TABS.length];
    private final LinearLayout[] panels = new LinearLayout[TABS.length];
    private ScrollView scroll;

    private void buildScreen() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setOnApplyWindowInsetsListener((v, insets) -> {
            int side = Look.dp(this, 12);
            if (Build.VERSION.SDK_INT >= 30) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                v.setPadding(side + bars.left, bars.top, side + bars.right, bars.bottom);
            } else {
                v.setPadding(side + insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                        side + insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            return insets;
        });

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Look.dp(this, 6), Look.dp(this, 10), Look.dp(this, 2), Look.dp(this, 8));
        TextView title = new TitleView(this);
        title.setTextSize(22);
        title.setTextColor(Look.GOLD);
        title.setSingleLine(true);
        top.setClipChildren(false); // room for the title's ring
        top.setClipToPadding(false);
        title.setTypeface(Typeface.SERIF);
        top.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        for (int i = 0; i < tells.length; i++) {
            tells[i] = Look.text(this, "", 12, Look.CREAM);
            tells[i].setSingleLine(true);
            tells[i].setPadding(Look.dp(this, 8), Look.dp(this, 4), Look.dp(this, 8), Look.dp(this, 4));
            LinearLayout.LayoutParams chip = new LinearLayout.LayoutParams(-2, -2);
            chip.setMarginStart(Look.dp(this, 5));
            top.addView(tells[i], chip);
        }
        tells[0].setContentDescription("Phone temperature");
        page.addView(top, new LinearLayout.LayoutParams(-1, -2));

        running = text(page, "");
        running.setTextColor(Look.GOLD);
        statusBox = new LinearLayout(this);
        statusBox.setOrientation(LinearLayout.VERTICAL);
        statusBox.setPadding(Look.dp(this, 4), Look.dp(this, 6), Look.dp(this, 4), Look.dp(this, 6));
        statusBox.setBackground(Look.box(this, Look.CARD, Look.GOLD, 1));
        statusBox.setVisibility(View.GONE);
        status = text(statusBox, "");
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(1000);
        LinearLayout.LayoutParams line = new LinearLayout.LayoutParams(-1, -2);
        line.setMargins(Look.dp(this, 8), 0, Look.dp(this, 8), 0);
        statusBox.addView(progress, line);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-1, -2);
        place.setMargins(Look.dp(this, 4), Look.dp(this, 4), Look.dp(this, 4), Look.dp(this, 6));
        page.addView(statusBox, place);
        statusBox.setOnClickListener(v -> { if (autoTesting()) { skipTest(); changedSettings(); } });

        LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        holder.setPadding(0, 0, 0, Look.dp(this, 16));
        scroll = new ScrollView(this);
        for (int i = 0; i < TABS.length; i++) {
            panels[i] = new LinearLayout(this);
            panels[i].setOrientation(LinearLayout.VERTICAL);
            holder.addView(panels[i], new LinearLayout.LayoutParams(-1, -2));
        }

        // MAKE: what the phone puts out
        LinearLayout root = panels[1];
        LinearLayout row = null;
        for (int i = 0; i < Config.NAMES.length; i++) {
            final int mode = i;
            if (i % 2 == 0) row = row(root);
            buttons[i] = Look.button(this, "");
            buttons[i].setOnClickListener(v -> toggle(mode));
            row.addView(buttons[i], Look.cell(this, 0, 1));
            paint(i);
        }
        root.addView(Look.heading(this, "Ready-made"));
        row = row(root);
        half(row, "Presets", () -> PresetMenu.show(this, engine.plugged() != null, this::usePreset));
        half(row, "Shuffle", this::startShuffle);
        button(root, "Thrift store mode", this::startThrift);
        LinearLayout advanced = new LinearLayout(this); // the fine adjustments, out of the way until wanted
        advanced.setOrientation(LinearLayout.VERTICAL);
        advanced.setVisibility(View.GONE);
        button(root, "Advanced", () -> advanced.setVisibility(advanced.getVisibility() == View.GONE ? View.VISIBLE : View.GONE));
        root.addView(advanced, new LinearLayout.LayoutParams(-1, -2));
        onBar = slider(advanced, 198, 48, p -> config.onMs = 20 + p * 10, () -> "On for " + config.onMs + " ms");
        offBar = slider(advanced, 198, 48, p -> config.offMs = 20 + p * 10, () -> "Off for " + config.offMs + " ms");
        hzBar = slider(advanced, 1000, 447, p -> config.hz = pitch(p), () -> "Pitch: " + Math.round(config.hz) + " Hz");
        rightBar = slider(advanced, 1000, 506, p -> config.rightHz = pitch(p), () -> "Right coil pitch: " + Math.round(config.rightHz) + " Hz");
        strengthBar = slider(advanced, 100, 40, p -> config.strength = p, () -> "Strength: " + config.strength + "%");
        slider(advanced, 120, 0, p -> runSec = p, () -> runSec == 0 ? "Runs until stopped" : "Runs for " + runSec + " s");
        stereoButton = button(advanced, Config.STEREO[0], () -> {
            config.stereo = (config.stereo + 1) % Config.STEREO.length;
            stereoButton.setText(Config.STEREO[config.stereo]);
            changedSettings();
        });
        colorButton = button(advanced, "Screen color: white", () -> {
            config.color = (config.color + 1) % Config.COLORS.length;
            colorButton.setText("Screen color: " + Config.COLORS[config.color]);
            changedSettings();
        });

        // WATCH: what the phone notices
        root = panels[2];
        row = row(root);
        watchButton = Look.main(this, "Start");
        watchButton.setOnClickListener(v -> startOrStop());
        row.addView(watchButton, Look.cell(this, 0, 1));
        half(row, "Saved", () -> openMap(new Intent().putExtra("saved", true)));
        summary = text(root, "Not watching");
        reading = text(root, "");
        graph = new Graph(this);
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(-1, Look.dp(this, 110));
        wide.setMargins(Look.dp(this, 4), Look.dp(this, 4), Look.dp(this, 4), Look.dp(this, 4));
        root.addView(graph, wide);
        pictureSwitch = toggle(root, "Sound picture", false, on -> togglePicture());
        soundPicture = new SoundPicture(this);
        soundPicture.setVisibility(View.GONE);
        LinearLayout.LayoutParams tall = new LinearLayout.LayoutParams(-1, Look.dp(this, 220));
        tall.setMargins(Look.dp(this, 4), Look.dp(this, 4), Look.dp(this, 4), Look.dp(this, 4));
        root.addView(soundPicture, tall);
        loudest = text(root, "");
        loudest.setVisibility(View.GONE);
        cameraSwitch = toggle(root, "Camera watch", false, on -> toggleCamera());
        preview = new ImageView(this);
        preview.setVisibility(View.GONE);
        root.addView(preview, new LinearLayout.LayoutParams(-1, Look.dp(this, 220)));
        radioBox = new LinearLayout(this);
        radioBox.setOrientation(LinearLayout.VERTICAL);
        radioBox.setVisibility(View.GONE);
        root.addView(radioBox, new LinearLayout.LayoutParams(-1, -2));
        radioButton = button(radioBox, "Listen for remotes", this::toggleRadio);
        bandButton = button(radioBox, "Band", () -> { radio.nextBand(); paintExtras(); });

        // lists that grow go last, so they never push a control out from under a finger
        root.addView(Look.heading(this, "Changes"));
        button(root, "What stood out", this::showStory);
        row = row(root);
        half(row, "Test a change", this::showChanges);
        half(row, "Sweep", this::startSweep);
        changeRows = new LinearLayout(this);
        changeRows.setOrientation(LinearLayout.VERTICAL);
        root.addView(changeRows, new LinearLayout.LayoutParams(-1, -2));
        signalsHeading = Look.heading(this, "Signals");
        root.addView(signalsHeading);
        toggle(root, "Show every signal", false, on -> { showAll = on; paintSignals(); });
        tiles = new TextView[watcher.signals.size()];
        for (int i = 0; i < tiles.length; i++) {
            final int signal = i;
            tiles[i] = Look.text(this, "", 14, Look.CREAM);
            tiles[i].setPadding(Look.dp(this, 14), Look.dp(this, 10), Look.dp(this, 14), Look.dp(this, 10));
            tiles[i].setOnClickListener(v -> graphed(signal));
            LinearLayout.LayoutParams each = new LinearLayout.LayoutParams(-1, -2);
            each.setMargins(Look.dp(this, 4), Look.dp(this, 3), Look.dp(this, 4), Look.dp(this, 3));
            root.addView(tiles[i], each);
        }

        // DEVICES: what is around
        root = panels[3];
        Button scan = Look.main(this, "Full scan");
        scan.setOnClickListener(v -> fullScan());
        root.addView(scan, wide());
        devicesButton = button(root, "Devices heard: 0", () -> devices.showAll());
        suggestButton = button(root, "", () -> devices.suggest()); // there only when there is something to suggest
        watchedButton = button(root, "", () -> devices.showWatched());
        doubtButton = button(root, "", () -> devices.showDoubts());
        doubtButton.setVisibility(View.GONE);
        suggestButton.setVisibility(View.GONE);
        watchedButton.setVisibility(View.GONE);
        button(root, "Warmer / colder finder", () -> devices.chooseSeek());
        button(root, "Sync another device", () -> {
            if (Walks.walking()) { toast("Stop the walk first"); return; }
            stopEverything();
            startActivity(new Intent(this, site.referralmarket.liminalmap.PairScreen.class));
        });
        button(root, "Close look", () -> {
            if (Walks.walking()) { toast("Stop the walk first"); return; }
            stopEverything();
            startActivity(new Intent(this, site.referralmarket.liminalmap.CloseLook.class));
        });

        // MORE
        root = panels[4];
        toggle(root, "Keep running when I leave", keep, on -> {
            keep = on;
            settings().edit().putBoolean("keep", keep).apply();
            if (keep && Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 4);
            }
            updateService();
        });
        root.addView(Look.heading(this, "Watching"));
        toggle(root, "Test changes automatically", autoCheck, on -> {
            autoCheck = on;
            settings().edit().putBoolean("auto", on).apply();
            if (!on && autoTesting()) { stopTest(); changedSettings(); }
            renderLog();
        });
        toggle(root, "Keep sound clips", false, on -> clips.on = on);
        slider(root, 50, settings().getInt("sensitivity", 20), p -> watcher.sensitivity = Math.max(1, p) / 10f, () -> "Sensitivity: " + watcher.sensitivity);
        root.addView(Look.heading(this, "Saved"));
        row = row(root);
        half(row, "Back up", () -> pick(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/zip").putExtra(Intent.EXTRA_TITLE,
                "Omitter backup " + new SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(new Date()) + ".zip"), EXPORT));
        half(row, "Restore", () -> pick(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"), IMPORT));
        row = row(root);
        half(row, "Share everything", this::shareAll);
        half(row, "Clear log", this::confirmClear);
        TextView kept = Look.text(this, "A backup is a full copy, sound clips and device names too, so keep it to yourself. "
                + "Share everything leaves the sound out and numbers the devices. Names you typed stay in.", 13, 0xFFC9D9D4);
        root.addView(kept);
        button(root, "Check for updates", () -> UpdateScreen.check(this));
        button(root, "Play clips", this::showClips);
        button(root, "My finds", this::showFinds);
        button(root, "Forget known devices", () -> new AlertDialog.Builder(this)
                .setTitle("Forget known devices?")
                .setPositiveButton("Forget", (d, w) -> { known.clear(); Tags.forget(this); toast("Forgotten"); })
                .setNegativeButton("Cancel", null)
                .show());
        button(root, "Forget device history", () -> new AlertDialog.Builder(this)
                .setTitle("Forget every device ever heard?")
                .setPositiveButton("Forget", (d, w) -> { history.clear(); forgetDeviceLists(); toast("Forgotten"); })
                .setNegativeButton("Cancel", null)
                .show());
        root.addView(Look.heading(this, "This phone"));
        button(root, "Check this phone", this::checkPhone);
        button(root, "Coil how-to", this::showHowTo);
        if (Build.VERSION.SDK_INT >= 33) button(root, "Add Full scan to quick settings", () ->
                getSystemService(StatusBarManager.class).requestAddTileService(
                        new ComponentName(this, ScanTile.class), "Full scan",
                        Icon.createWithResource(this, R.drawable.tile), getMainExecutor(), result -> { }));
        TextView about = text(root, "Version " + version());
        about.setTextColor(0xFFC9D9D4);
        about.setTextSize(13);

        scroll.addView(holder);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        // within reach of a thumb, whatever else is open
        LinearLayout always = row(page);
        allButton = Look.main(this, "Start all");
        allButton.setOnClickListener(v -> {
            if (busy()) stopAll(); else startAll();
        });
        always.addView(allButton, Look.cell(this, 0, 1));
        markButton = Look.main(this, "It happened");
        markButton.setOnClickListener(v -> happened());
        always.addView(markButton, Look.cell(this, 0, 1));
        LinearLayout tabBar = row(page);
        for (int i = 0; i < TABS.length; i++) {
            final int tab = i;
            tabButtons[i] = Look.button(this, TABS[i]);
            tabButtons[i].setTextSize(13);
            tabButtons[i].setPadding(0, 0, 0, 0);
            tabButtons[i].setMinWidth(0);
            tabButtons[i].setMinimumWidth(0);
            tabButtons[i].setOnClickListener(v -> openTab(tab));
            tabBar.addView(tabButtons[i], new LinearLayout.LayoutParams(0, -2, 1));
        }
        panels[2].addOnLayoutChangeListener((v, l, t, right, b, ol, ot, or, ob) -> holdStill());
        showTab(1);
        setContentView(page);
    }

    private View signalsHeading;
    private int signalsTop;

    /** The changes above get longer. If the signals are being looked at, they stay where they are. */
    private void holdStill() {
        int before = signalsTop, at = scroll.getScrollY();
        signalsTop = signalsHeading.getTop();
        if (at > 0 && before < at + scroll.getHeight() && panels[2].getVisibility() == View.VISIBLE) {
            scroll.scrollBy(0, signalsTop - before);
        }
    }

    /** Puts one reading on the graph, and the graph on screen. */
    private void graphed(int signal) {
        meter = signal;
        reading.setText("");
        graph.clear();
        paintSignals();
        scroll.smoothScrollTo(0, 0);
    }

    private LinearLayout.LayoutParams wide() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        int gap = Look.dp(this, 4);
        p.setMargins(gap, gap, gap, gap);
        return p;
    }

    private interface Flip { void to(boolean on); }

    private Switch toggle(LinearLayout root, String label, boolean on, Flip flip) {
        Switch s = Look.toggle(this, label, on);
        s.setOnClickListener(v -> flip.to(s.isChecked()));
        root.addView(s, wide());
        return s;
    }

    private void openTab(int tab) {
        if (tab == 0) {
            openMap(new Intent());
            return;
        }
        showTab(tab);
        if (tab == 3 && !watcher.running()) watch(); // nothing is heard until something is listening
    }

    private void showTab(int tab) {
        for (int i = 0; i < TABS.length; i++) {
            boolean on = i == tab;
            panels[i].setVisibility(on ? View.VISIBLE : View.GONE);
            tabButtons[i].setTextColor(on ? Look.GOLD : 0xFFC9D9D4);
            tabButtons[i].setTypeface(on ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            tabButtons[i].setSelected(on);
            Look.press(this, tabButtons[i], 0, 0, 0);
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
        root.addView(b, wide());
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
        bar.setTag(t);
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

    private boolean autoTesting() { return testing != null && !manualStart && finder.running(); }

    /** The person comes first: drop an automatic check instead of fighting over the outputs. */
    private void skipTest() {
        finder.cancel();
        testing.verdict = "Skipped";
        testing = null;
        showStatus("");
        renderLog();
    }

    private void toggle(int mode) {
        lastTouch = SystemClock.elapsedRealtime();
        if (mode == Config.TORCH && eye.running()) { toast("The camera is using the flashlight"); return; }
        if (autoTesting()) skipTest();
        if (thrifting) { thrifting = false; handler.removeCallbacks(thriftTick); markButton.setText("It happened"); showStatus(""); }
        if (finder.running() || sweep.running() || hunting != null) { stopAll(); return; }
        if (!config.has(mode)) {
            wantedOutput = mode;
            wantedPreset = null;
            if (!ready(mode)) return;
            wantedOutput = -1;
        }
        if (shuffling) { shuffling = false; handler.removeCallbacks(shuffleTick); showStatus(""); }
        config.mask ^= 1 << mode;
        paint(mode);
        changedSettings();
    }

    /** Everything that can run right now. Screen flash is left out because it hides the app. */
    private void startAll() {
        List<String> missing = new ArrayList<>();
        if (!watcher.running()) {
            missing.addAll(Compat.missing(this, SENSES));
        }
        String[] needed = Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.NEARBY_WIFI_DEVICES}
                : new String[]{Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION};
        missing.addAll(Compat.missing(this, needed));
        // ask once; after that, run with whatever was allowed
        if (!missing.isEmpty() && !asked) {
            asked = true;
            startAllPending = true;
            requestPermissions(missing.toArray(new String[0]), 1);
            return;
        }
        if (!watcher.running()) startWatching();
        BluetoothAdapter adapter = getSystemService(BluetoothManager.class).getAdapter();
        lastTouch = SystemClock.elapsedRealtime();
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

    private boolean saidQuiet;

    /** A sound nobody turned the volume up for is an output that isn't really on. Said once each time the speaker is switched on. */
    private void hearable() {
        if (!config.has(Config.SPEAKER)) { saidQuiet = false; return; }
        AudioManager audio = getSystemService(AudioManager.class);
        int most = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        if (saidQuiet || audio.getStreamVolume(AudioManager.STREAM_MUSIC) > most / 5) return;
        saidQuiet = true;
        new AlertDialog.Builder(this).setTitle("Volume is low")
                .setPositiveButton("Turn it up", (d, w) -> {
                    try { audio.setStreamVolume(AudioManager.STREAM_MUSIC, most * 3 / 5, AudioManager.FLAG_SHOW_UI); }
                    catch (SecurityException e) { toast("Do not disturb is on, so use the volume buttons"); }
                })
                .setNegativeButton("Leave it", null)
                .show();
    }

    private void changedSettings() {
        if (autoTesting()) { lastTouch = SystemClock.elapsedRealtime(); skipTest(); }
        if (finder.running() || sweep.running() || hunting != null) return;
        if (!(held && Walks.walking())) engine.apply(config); else engine.stop();
        hearable();
        lastOutputChange = SystemClock.elapsedRealtime();
        handler.removeCallbacks(timeUp);
        if (config.mask != 0 && runSec > 0) handler.postDelayed(timeUp, runSec * 1000L);
        keepScreenOn();
    }

    /** Ends whatever is testing or searching. The outputs you chose stay chosen. */
    private void stopTests(boolean tryAgain) {
        finder.cancel();
        sweep.cancel();
        hunting = null;
        handler.removeCallbacks(huntTick);
        if (thrifting) { // what it was putting out was its own, not your choice
            thrifting = false;
            handler.removeCallbacks(thriftTick);
            markButton.setText("It happened");
            config.mask = 0;
            for (int i = 0; i < buttons.length; i++) paint(i);
        }
        seeking = null;
        handler.removeCallbacks(seekTick);
        if (beeper != null) { beeper.release(); beeper = null; }
        engine.stop();
        if (testing != null) {
            testing.verdict = tryAgain && !manualStart ? null : atOnce(testing); // one that was cut off gets another go
            testing = null;
            renderLog();
        }
        showStatus("");
    }

    private void stopAll() {
        handler.removeCallbacks(scanDone);
        scanning = false;
        shuffling = false;
        handler.removeCallbacks(shuffleTick);
        handler.removeCallbacks(timeUp);
        if (config.mask != 0) lastOutputChange = SystemClock.elapsedRealtime();
        config.mask = 0;
        stopTests(false);
        for (int i = 0; i < buttons.length; i++) paint(i);
        keepScreenOn();
    }

    /** A test that runs while the phone is being carried along tells nothing, so it waits for a stop. */
    private void guardTests() {
        if (!finder.running() && !sweep.running()) return;
        long now = SystemClock.elapsedRealtime();
        boolean auto = testing != null && !manualStart;
        if (!(auto ? watcher.motion.busy(now) : watcher.motion.going(now))) return;
        stopTests(true);
        changedSettings(); // your own outputs go back on
        if (!auto) toast("Test stopped, you're riding");
    }

    private boolean riding() {
        if (!watcher.running() || !watcher.motion.going(SystemClock.elapsedRealtime())) return false;
        toast("Tests wait until you stop");
        return true;
    }

    private boolean active() {
        return config.mask != 0 || watcher.running() || finder.running() || sweep.running() || hunting != null || seeking != null;
    }

    private void keepScreenOn() {
        if (active()) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        updateService();
    }

    private void updateService() {
        try {
            if (keep && active()) {
                if (!KeepService.up) startForegroundService(new Intent(this, KeepService.class));
            } else if (KeepService.up) {
                stopService(new Intent(this, KeepService.class));
            }
        } catch (RuntimeException ignored) { } // Android refuses some starts from behind
    }

    private boolean ready(int mode) {
        if (mode == Config.COIL && engine.plugged() == null) { showHowTo(); return false; }
        if (mode == Config.VIBRATE && !engine.hasVibrator()) { toast("This phone does not vibrate"); return false; }
        if (mode == Config.NFC) {
            if (engine.nfc == null) { toast("This phone has no NFC"); return false; }
            if (!engine.nfc.isEnabled()) {
                toast("Turn NFC on first");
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
        return Compat.granted(this, permission);
    }

    private boolean ask(String... permissions) {
        List<String> missing = Compat.missing(this, permissions);
        if (missing.isEmpty()) return false;
        requestPermissions(missing.toArray(new String[0]), 1);
        return true;
    }

    private void watch() {
        if (watcher.running()) {
            stopEverything();
            return;
        }
        List<String> missing = Compat.missing(this, SENSES);
        if (missing.isEmpty()) startWatching();
        else requestPermissions(missing.toArray(new String[0]), 5); // starts either way once answered
    }

    private void openMoment(long id) { MomentScreen.show(this, recorder, clips, id); }

    /** What cannot be heard because the person said no. */
    private String refused() {
        List<String> off = new ArrayList<>();
        boolean place = granted(Manifest.permission.ACCESS_FINE_LOCATION);
        if (!granted(Manifest.permission.RECORD_AUDIO)) off.add("sound");
        // before Android 12 hearing Bluetooth hung on location
        if (!granted(Manifest.permission.BLUETOOTH_SCAN) || (Build.VERSION.SDK_INT < 31 && !place)) off.add("Bluetooth");
        if (!place) off.add("Wi-Fi and satellites (they need precise location)");
        return String.join(", ", off);
    }

    private void startWatching() {
        notAllowed = refused();
        timeline.begin("Started watching. " + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE
                + ", Omitter " + version() + ", sensitivity " + watcher.sensitivity + (notAllowed.isEmpty() ? "" : ". Not allowed: " + notAllowed));
        sessionChanges = 0;
        latest = "";
        newBluetooth = newWifi = 0;
        beat.clear();
        beatsKept.clear();
        watcher.start();
        watchStarted = SystemClock.elapsedRealtime();
        int kept = timeline.list().length;
        if (kept >= Shelf.WARN) watcher.news.accept(kept + " recordings kept. Past " + Shelf.FULL
                + " the oldest is cut down to its summary. Back up first to keep them whole");
        paintStart();
        keepScreenOn();
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (permissions.length == 0) { // the question was dismissed
            startAllPending = scanPending = picturePending = false;
            wantedOutput = -1;
            wantedPreset = null;
            return;
        }
        if (code == 4) return;
        if (code == 2) {
            if (granted(Manifest.permission.CAMERA)) toggleCamera(); else toast("Not allowed");
            return;
        }
        if (startAllPending) { startAllPending = false; startAll(); return; }
        if (scanPending) { scanPending = false; fullScan(); return; }
        if (code == 5) { // watches with whatever was allowed
            if (!watcher.running()) startWatching();
            if (picturePending && granted(Manifest.permission.RECORD_AUDIO)) togglePicture();
            picturePending = false;
        }
        else if (wantedOutput >= 0) {
            int mode = wantedOutput;
            wantedOutput = -1;
            if (Compat.missing(this, permissions).isEmpty()) toggle(mode); else toast("Not allowed");
        } else if (wantedPreset != null) {
            Preset preset = wantedPreset;
            wantedPreset = null;
            if (Compat.missing(this, permissions).isEmpty()) usePreset(preset);
        }
    }

    private void noticed(int signal, float from, float to) {
        if (Walks.moving()) return; // different because the phone moved, which the map already shows
        long now = SystemClock.elapsedRealtime();
        if (signal == Watcher.PRESSURE && watcher.motion.pocketed(now)) return; // a squeeze in a pocket, not the air
        boolean riding = watcher.motion.going(now);
        finder.changed(signal);
        sweep.changed(signal);
        Config suspect = engine.recent(10000);
        Watcher.Signal g = watcher.signals.get(signal);
        String plain = Rules.plain(g.name, from, to);
        String what = plain + "\n" + g.name + " " + Rules.change(from, to) + " " + g.unit;
        // turning the phone changes what its own sensors read, which says nothing about the room
        boolean moved = handled() && Rules.self(g.name, 1 << Config.VIBRATE | 1 << Config.TORCH);
        sessionChanges++;
        latest = plain + ", " + LogStore.time();
        boolean own = Rules.self(g.name, suspect.mask)
                || (Walks.walking() && watcher.chirpsHeard() && signal == Watcher.SOUND);
        if (own) what += " " + Digest.OWN;
        else if (riding) what += " " + Digest.RIDING;
        else if (moved) what += " " + Digest.MOVED;
        long moment = recorder.mark(g.name, own); // kept either way, so a wrong guess can be looked at
        if (!own && !moved && !riding) clips.trigger(moment);
        if (!own && !moved && !riding && !finder.running() && !sweep.checking()) Walks.change(moment, what);
        if (finder.running() || sweep.checking()) { // on the record, but not one more thing to test
            what += "\nDuring a test: " + (finder.running() ? finder.step() : "checking this phone");
            timeline.add(Timeline.CHANGE, moment, what);
            save(LogStore.time() + "  " + what.replace("\n", " | ") + " | running: " + suspect.describe());
            return;
        }
        timeline.add(Timeline.CHANGE, moment, what);
        String text = LogStore.time() + "  " + what;
        Change change = new Change(signal, text, suspect);
        change.moment = moment;
        changes.add(0, change);
        change.verdict = riding && !own ? "You were riding" : moved && !own ? "The phone was moved" : atOnce(change);
        if (changes.size() > 100) changes.remove(changes.size() - 1);
        renderLog();
        save(text.replace("\n", " | ") + " | running: " + suspect.describe());
    }

    /** A change only the person can notice. */
    private void happened() {
        if (watcher.running() && watcher.motion.covered()) { // in a pocket the screen gets brushed
            toast("Not marked, the top of the phone is covered");
            return;
        }
        if (finder.manual()) { // this tap is the answer to a trial; do not give away what is running
            finder.changed(Finder.MANUAL);
            if (watcher.running()) timeline.add(Timeline.YOU, recorder.mark("", false), "it happened. During a test: " + finder.step());
            toast("Counted");
            return;
        }
        if (thrifting) { keepFind(); return; }
        Config suspect = engine.recent(10000);
        String text = LogStore.time() + "  It happened, marked by you";
        Change change = new Change(Finder.MANUAL, text, suspect);
        if (watcher.running()) {
            change.moment = recorder.mark("", false);
            clips.trigger(change.moment);
            timeline.add(Timeline.YOU, change.moment, "it happened. Running: " + suspect.describe()
                    + (finder.running() ? "\nDuring a test: " + finder.step() : ""));
            Walks.change(change.moment, "You marked that something happened");
        }
        changes.add(0, change);
        if (changes.size() > 100) changes.remove(changes.size() - 1);
        renderLog();
        save(text + " | running: " + suspect.describe());
        toast(suspect.mask == 0 ? "Marked, nothing was running" : "Marked: " + suspect.names());
    }

    private void seek(Watcher.Device device) {
        stopAll();
        if (!watcher.running()) { toast("Press Start first"); return; }
        seeking = device;
        seekSmooth = seekThen = device.strength;
        seekHeard = device.lastSeen;
        seekCompared = SystemClock.elapsedRealtime();
        seekTrend = "";
        try {
            beeper = new ToneGenerator(AudioManager.STREAM_MUSIC, 80);
        } catch (RuntimeException e) {
            toast("No sound for this, watch the screen");
        }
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
                seekTrend = change > 3 ? ", warmer" : change < -3 ? ", colder" : ", about the same";
                seekThen = seekSmooth;
                seekCompared = now;
            }
            String name = devices.called(seeking);
            if (name.isEmpty()) name = "Unnamed " + seeking.address;
            boolean quiet = now - seeking.lastSeen > (seeking.kind.equals("Wi-Fi") ? 40000 : 8000);
            double closeness = Math.max(0, Math.min(1, (seekSmooth + 95) / 55));
            say(name + "\n" + (quiet ? "Lost it, go back a little" : Math.round(seekSmooth) + " dBm" + seekTrend), quiet ? 0 : closeness);
            if (!quiet && beeper != null) beeper.startTone(ToneGenerator.TONE_PROP_BEEP, 60);
            handler.postDelayed(this, quiet ? 1000 : Math.round(1500 - 1350 * closeness));
        }
    };

    private void usePreset(Preset preset) {
        stopAll();
        int wanted = preset.config.mask, got = 0;
        wantedOutput = -1;
        wantedPreset = preset;
        for (int i = 0; i < Config.NAMES.length; i++) {
            if ((wanted & (1 << i)) != 0 && ready(i)) got |= 1 << i;
        }
        if (got == wanted) wantedPreset = null;
        if (got != 0) load(preset.config, got);
    }

    /** Moves the sliders to a preset, then starts it. */
    private void load(Config p, int mask) {
        lastTouch = SystemClock.elapsedRealtime(); // picking one is hands on, so no test cuts in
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
            showStatus("Shuffle: " + next.label() + "\nTap It happened if something answers");
            handler.postDelayed(this, 20000);
        }
    };

    private void showStatus(String text) {
        if (autoTesting() && !text.isEmpty()) text += "\nTap here to skip";
        say(testing == null || text.isEmpty() ? text : "Testing: " + testing.text + "\n" + text,
                text.isEmpty() ? -1 : finder.running() ? finder.progress() : sweep.running() ? sweep.progress() : -1);
    }

    /** Something is going on that Stop all would end. */
    private boolean busy() {
        return config.mask != 0 || finder.running() || sweep.running() || hunting != null || seeking != null || scanning;
    }

    private void paintAll() { put(allButton, busy() ? "Stop all" : "Start all"); }

    /** The box over everything. done is 0 to 1, or -1 for no bar. */
    private void say(String text, double done) {
        put(status, text);
        statusBox.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        progress.setVisibility(done < 0 ? View.GONE : View.VISIBLE);
        if (done >= 0) progress.setProgress((int) Math.round(done * 1000));
        paintAll();
    }

    /** Slow or environmental readings cannot be judged in a few seconds, and copies repeat another signal. */
    private boolean checkable(int signal) {
        if (signal >= Watcher.BLUETOOTH && signal <= Watcher.VOLTAGE) return false;
        String name = watcher.signals.get(signal).name;
        return signal != watcher.radio && !name.contains("(raw, uncorrected)") && !name.equals("linear_acceleration")
                && !name.contains("Light Strm");
    }

    /** What can be said about a change without testing it, or null if it is worth a test. */
    private String atOnce(Change c) {
        if (c.signal < 0) return null; // only you can judge your own marks
        if (c.suspect.mask == 0) return "Seen " + times(c) + ", nothing was running";
        if (Rules.self(watcher.signals.get(c.signal).name, c.suspect.mask)) return Rules.LIKELY_ITSELF;
        if (!checkable(c.signal)) return "Seen " + times(c) + ", too slow to test";
        return null;
    }

    /** How often this reading has changed with the same outputs, among the changes still listed. */
    private String times(Change like) {
        int n = 0;
        for (Change c : changes) if (c.signal == like.signal && c.suspect.mask == like.suspect.mask) n++;
        return n < 2 ? "once" : n + " times";
    }

    /** Re-tests the oldest unchecked change, one signal at a time, while outputs are on. */
    private void autoNext() {
        if (SystemClock.elapsedRealtime() - lastTouch < 20000) return; // wait until hands are off
        if (Walks.walking()) return; // the walk comes first
        if (watcher.motion.busy(SystemClock.elapsedRealtime())) return; // and so does getting somewhere
        if (!autoCheck || shuffling || thrifting || hunting != null || !watcher.running() || finder.running() || sweep.running() || config.mask == 0) return;
        if (!checkNext(false)) checkNext(true); // real suspects first, then what is probably the phone itself
    }

    /** Starts the oldest check of one kind. False when there was none. */
    private boolean checkNext(boolean own) {
        boolean copied = false;
        for (int i = changes.size() - 1; i >= 0; i--) {
            Change c = changes.get(i);
            if (c.signal < 0) continue; // "It happened" needs you, so it waits for a tap
            if (own ? !Rules.LIKELY_ITSELF.equals(c.verdict) || !checkable(c.signal) : c.verdict != null) continue;
            String key = c.signal + ":" + c.suspect.mask;
            if (checked.containsKey(key)) { c.verdict = checked.get(key); copied = true; continue; }
            if (c.suspect.has(Config.COIL) && engine.plugged() == null) continue;
            testing = c;
            manualStart = false;
            c.verdict = Change.TESTING;
            handler.removeCallbacks(timeUp);
            finder.start(c.signal, c.suspect, own);
            keepScreenOn();
            renderLog();
            return true;
        }
        if (copied) renderLog();
        return false;
    }

    private void stopTest() {
        finder.cancel();
        if (testing != null) testing.verdict = atOnce(testing);
        testing = null;
        showStatus("");
        renderLog();
    }

    private void renderLog() {
        changeRows.removeAllViews();
        List<Change> shown = Change.distinct(changes); // the rest are in Sessions
        for (int i = 0; i < Math.min(8, shown.size()); i++) {
            Change c = shown.get(i);
            String verdict = c.verdict != null ? c.verdict : c.signal < 0 || !autoCheck ? "Not tested" : "Waiting to be tested";
            SpannableString words = new SpannableString(c.text + "\n" + verdict);
            words.setSpan(new ForegroundColorSpan(Look.GOLD), c.text.length() + 1, words.length(), 0);
            TextView row = Look.text(this, "", 14, Look.CREAM);
            row.setText(words);
            row.setPadding(Look.dp(this, 14), Look.dp(this, 10), Look.dp(this, 14), Look.dp(this, 10));
            Look.press(this, row, Look.CARD, 0, 0);
            row.setOnClickListener(v -> choose(c));
            changeRows.addView(row, wide());
        }
        Change.save(this, "changes.tsv", changes, watcher.signals);
    }

    private void startSweep() {
        if (Walks.walking()) { toast("Stop the walk first"); return; }
        if (!watcher.running()) { toast("Press Start first"); return; }
        if (config.mask == 0) { toast("Turn an output on first"); return; }
        if (riding()) return;
        finder.cancel();
        handler.removeCallbacks(timeUp);
        sweep.start(config);
        keepScreenOn();
    }

    private void showChanges() {
        if (changes.isEmpty()) { toast("No changes yet"); return; }
        List<Change> shown = Change.distinct(changes);
        String[] rows = new String[shown.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = shown.get(i).text + "\n" + shown.get(i).suspect.names()
                + (shown.get(i).verdict == null ? "" : "\n" + shown.get(i).verdict);
        new AlertDialog.Builder(this)
                .setTitle("Changes")
                .setItems(rows, (d, which) -> choose(shown.get(which)))
                .show();
    }

    private void choose(Change change) {
        new AlertDialog.Builder(this)
                .setTitle(change.text)
                .setItems(new String[]{"Readings", "Repeat it", "Find what causes it", "I know what it was"}, (d, which) -> {
                    if (which == 0) {
                        if (change.moment == 0) toast("No readings for this one"); else openMoment(change.moment);
                    } else if (which == 1) hunt(change);
                    else if (which == 2) confirmFind(change);
                    else explain(change);
                })
                .show();
    }

    private void explain(Change change) {
        EditText answer = new EditText(this);
        answer.setHint("A door, a car, the fridge");
        new AlertDialog.Builder(this).setTitle("What was it?")
                .setView(answer)
                .setPositiveButton("Save", (d, w) -> {
                    String what = answer.getText().toString().trim();
                    if (what.isEmpty()) return;
                    if (testing == change) stopAll();
                    change.verdict = "You said: " + what;
                    timeline.add(Timeline.YOU, change.moment, what + "\n" + change.text);
                    renderLog();
                    save(change.text.replace("\n", " | ") + " | " + change.verdict);
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Pulses the cause while you move things around. */
    private void hunt(Change change) {
        if (Walks.walking()) { toast("Stop the walk first"); return; }
        Config cause = confirmed.containsKey(change.signal) ? confirmed.get(change.signal) : change.suspect;
        if (cause.mask == 0) { toast("Nothing was running then"); return; }
        if (cause.has(Config.COIL) && engine.plugged() == null) { showHowTo(); return; }
        stopAll();
        hunting = change;
        huntCause = cause.copy();
        huntOn = false;
        huntLastOn = huntLastOff = "-";
        if (change.signal >= 0) {
            if (!watcher.running()) startWatching();
            meter = change.signal;
            graph.clear();
            showTab(2);
        }
        huntTick.run();
        keepScreenOn();
    }

    private final Runnable huntTick = new Runnable() {
        @Override public void run() {
            if (hunting == null) return;
            if (huntCount > 0) {
                String average = Rules.number((float) (huntSum / huntCount));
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
        StringBuilder b = new StringBuilder("Repeating ").append(huntCause.names()).append(huntOn ? ": on" : ": off");
        if (hunting.signal >= 0) {
            Watcher.Signal g = watcher.signals.get(hunting.signal);
            if (g.seen) {
                huntSum += g.value;
                huntCount++;
                b.append("\n" + g.name + " now " + Rules.number(g.value) + " " + g.unit)
                        .append(huntLastOff.equals("-") ? "" : "\nWith it " + huntLastOn + ", without " + huntLastOff);
            }
        }
        say(b.toString(), -1);
    }

    private void confirmFind(Change change) {
        if (change.suspect.mask == 0) { toast("Nothing was running then"); return; }
        if (change.signal != Finder.MANUAL && !watcher.running()) { toast("Press Start first"); return; }
        if (change.suspect.has(Config.COIL) && engine.plugged() == null) { showHowTo(); return; }
        if (Rules.measured.isEmpty() && !settings().getBoolean("askedCheck", false)) {
            settings().edit().putBoolean("askedCheck", true).apply();
            new AlertDialog.Builder(this).setTitle("Check this phone first?")
                    .setMessage("It learns which readings each output moves by itself, so the test isn't fooled by them. About 4 minutes.")
                    .setPositiveButton("Check it", (d, w) -> checkPhone())
                    .setNegativeButton("Test anyway", (d, w) -> confirmFind(change))
                    .show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Find what causes it")
                .setMessage(change.text + "\n\nRunning then: " + change.suspect.describe()
                        + "\n\nThis runs it again and again, mixed with runs of nothing. "
                        + (change.signal == Finder.MANUAL
                        ? "Tap It happened each time you notice it, or the screen itself while it flashes. "
                        + "About 6 minutes for a yes or no, then up to 5 more for each output on its own. "
                        : "About 4 minutes for a yes or no, then up to 7 more for each output on its own. ")
                        + "Leave the phone where it was.")
                .setPositiveButton("Start", (d, w) -> {
                    if (Walks.walking()) { toast("Stop the walk first"); return; }
                    if (riding()) return;
                    stopAll();
                    testing = change;
                    manualStart = true;
                    finder.start(change.signal, change.suspect, false);
                    keepScreenOn();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void found(String report) {
        showStatus("");
        boolean own = testing != null && testing.signal >= 0 && finder.linked()
                && Rules.self(watcher.signals.get(testing.signal).name, finder.cause().mask);
        String maybe = own ? "\nCould be the phone itself" : "";
        report += maybe;
        save(report);
        timeline.add(Timeline.RESULT, 0, (testing == null ? "" : testing.signal < 0 ? "What you noticed: " : watcher.signals.get(testing.signal).name + ": ")
                + report.trim());
        if (testing != null && finder.linked()) confirmed.put(testing.signal, finder.cause());
        if (testing != null && !manualStart) { // automatic: note the answer and carry on, no pop-up
            String answer = finder.verdict() + (finder.linked() ? "\n" + (own ? "With " : "Smallest set: ") + finder.cause().names() : "") + maybe;
            testing.verdict = answer;
            checked.put(testing.signal + ":" + testing.suspect.mask, answer);
            int confirmedSignal = testing.signal;
            testing = null;
            renderLog();
            changedSettings();
            if (finder.linked() && !own) {
                newEffect(watcher.signals.get(confirmedSignal).name, answer);
            }
            return;
        }
        keepScreenOn();
        if (testing != null) { testing.verdict = finder.verdict() + maybe; testing = null; renderLog(); }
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
            flashView.setOnClickListener(v -> { if (finder.manual() || thrifting) happened(); else stopAll(); });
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

    private void save(String line) {
        if (!log.add(line)) toast("Could not save the log");
    }

    /** Opens Android's own file screen. */
    private void pick(Intent what, int request) {
        leaving = true;
        try {
            startActivityForResult(what.addCategory(Intent.CATEGORY_OPENABLE), request);
        } catch (ActivityNotFoundException e) {
            leaving = false;
            toast("This phone has no file picker");
        }
    }

    private void exportTo(Uri file) {
        saveHistory();
        known.save();
        recorder.flush();
        AlertDialog busy = new AlertDialog.Builder(this).setMessage("Backing up").setCancelable(false).show();
        String version = version();
        new Thread(() -> {
            String said;
            try (OutputStream out = getContentResolver().openOutputStream(file)) {
                Backup.write(this, out, version);
                said = "Backed up";
            } catch (IOException | RuntimeException e) {
                said = "Back up failed: " + e.getMessage();
            }
            String last = said;
            handler.post(() -> { busy.dismiss(); toast(last); });
        }).start();
    }

    private void importFrom(Uri file) {
        stopEverything();
        AlertDialog busy = new AlertDialog.Builder(this).setMessage("Restoring").setCancelable(false).show();
        replaced = true;
        new Thread(() -> {
            String wrong = null;
            try (InputStream in = getContentResolver().openInputStream(file)) {
                Backup.read(this, in);
            } catch (IOException | RuntimeException e) {
                wrong = String.valueOf(e.getMessage());
            }
            String why = wrong;
            handler.post(() -> {
                busy.dismiss();
                toast(why == null ? "Restored" : "Restore failed: " + why);
                if (why == null) recreate(); else replaced = false;
            });
        }).start();
    }

    private void forgetDeviceLists() {
        File[] all = new File(getFilesDir(), "devices").listFiles();
        if (all != null) for (File f : all) f.delete();
    }

    private void confirmClear() {
        new AlertDialog.Builder(this)
                .setTitle("Clear log?")
                .setMessage("This erases the log, the changes and their results, and the devices heard. Saved recordings stay.")
                .setPositiveButton("Clear", (d, w) -> clearAll())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void clearAll() {
        if (finder.running()) { stopTest(); changedSettings(); }
        if (!log.clear()) { toast("Could not clear the log"); return; }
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

    private void shareAll() {
        saveHistory();
        known.save();
        recorder.flush();
        startActivity(new Intent(this, ShareAll.class));
    }

    /** Cycles things that set off cheap toys and sensors, until something answers. */
    private void startThrift() {
        if (Walks.walking()) { toast("Stop the walk first"); return; }
        stopAll();
        thrifting = true;
        thriftStep = 0;
        markButton.setText("That did it");
        thriftTick.run();
    }

    private final Runnable thriftTick = new Runnable() {
        @Override public void run() {
            if (!thrifting) return;
            List<Preset> steps = new ArrayList<>();
            for (Preset p : Preset.ALL) {
                if ((p.name.startsWith("Thrift") || p.name.startsWith("Toys"))
                        && (p.config.mask & available()) == p.config.mask) steps.add(p);
            }
            Preset next = steps.get(thriftStep++ % steps.size());
            thriftName = next.name;
            thriftConfig = next.config.copy();
            load(next.config, next.config.mask);
            showStatus("Thrift store: " + next.label() + "\nTap That did it when something answers");
            handler.postDelayed(this, 8000);
        }
    };

    private void keepFind() {
        List<Change> finds = Change.load(this, "finds.tsv", watcher.signals);
        finds.add(0, new Change(Finder.MANUAL, LogStore.time() + "  " + thriftName, thriftConfig.copy()));
        Change.save(this, "finds.tsv", finds, watcher.signals);
        timeline.add(Timeline.YOU, 0, "that did it. " + thriftName + ", " + thriftConfig.describe());
        save(LogStore.time() + "  That did it: " + thriftName + " | " + thriftConfig.describe());
        handler.removeCallbacks(thriftTick);
        handler.postDelayed(thriftTick, 15000); // stay on it a while to see it again
        toast("Saved. Staying on this one a while");
    }

    private void showFinds() {
        List<Change> finds = Change.load(this, "finds.tsv", watcher.signals);
        if (finds.isEmpty()) { toast("No finds yet"); return; }
        String[] rows = new String[finds.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = finds.get(i).text + "\n" + finds.get(i).suspect.names();
        new AlertDialog.Builder(this).setTitle("My finds")
                .setItems(rows, (d, i) -> {
                    stopAll();
                    load(finds.get(i).suspect, finds.get(i).suspect.mask);
                })
                .setNegativeButton("Close", null)
                .show();
    }

    private void toggleCamera() {
        if (eye.running()) { eye.stop(); paintExtras(); return; }
        if (!granted(Manifest.permission.CAMERA)) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 2);
            return;
        }
        if (!watcher.running()) startWatching();
        if (config.has(Config.TORCH)) toggle(Config.TORCH);
        engine.cameraBusy = true;
        eye.start();
        paintExtras();
        toast("Prop the phone up so it stays still");
    }

    private void togglePicture() {
        boolean show = watcher.spectrum == null;
        if (show && !watcher.running()) watch();
        if (show && !granted(Manifest.permission.RECORD_AUDIO)) {
            pictureSwitch.setChecked(false);
            picturePending = !watcher.running();
            if (watcher.running()) toast("The microphone is not allowed");
            return;
        }
        watcher.spectrum = show ? soundPicture::add : null;
        pictureSwitch.setChecked(show);
        soundPicture.setVisibility(show ? View.VISIBLE : View.GONE);
        loudest.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void paintLoudest() {
        if (watcher.spectrum == null) return;
        double hz = watcher.running() ? soundPicture.loudest() : 0;
        Config live = engine.current();
        boolean ours = live.has(Config.SPEAKER) && Math.abs(hz - live.hz) < Math.max(30, live.hz * 0.03);
        put(loudest, !watcher.running() ? "Not watching" : hz == 0 ? "No clear pitch"
                : String.format(Locale.US, "Loudest near %,d Hz", Math.round(hz)) + (ours ? " (this phone's own tone)" : ""));
    }

    private void showClips() {
        File[] files = clips.list();
        if (files.length == 0) { toast("No clips yet"); return; }
        String[] names = new String[files.length];
        for (int i = 0; i < names.length; i++) names[i] = files[i].getName().replace(".wav", "");
        new AlertDialog.Builder(this).setTitle("Sound clips")
                .setItems(names, (d, i) -> clips.play(files[i]))
                .setNeutralButton("Delete all", (d, w) -> clips.clear())
                .setNegativeButton("Close", null)
                .show();
    }

    private void toggleRadio() {
        if (radio.running()) { radio.stop(); paintExtras(); return; }
        try {
            leaving = true;
            startActivityForResult(Radio.driver(), 3);
        } catch (ActivityNotFoundException e) {
            leaving = false;
            new AlertDialog.Builder(this).setTitle("Needs another app")
                    .setMessage("The plug-in receiver runs through a free app called Rtl-sdr driver. Install it, then try again.")
                    .setPositiveButton("OK", null)
                    .show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        leaving = false;
        if (request == EXPORT || request == IMPORT) {
            if (result != RESULT_OK || data == null || data.getData() == null) return;
            if (request == EXPORT) exportTo(data.getData());
            else new AlertDialog.Builder(this)
                    .setTitle("Restore?")
                    .setMessage("This replaces everything saved here now, except maps. Maps are added to yours.")
                    .setPositiveButton("Replace", (d, w) -> importFrom(data.getData()))
                    .setNegativeButton("Cancel", null)
                    .show();
            return;
        }
        if (request != 3) return;
        if (result != RESULT_OK) {
            String why = data == null ? null : data.getStringExtra("detailed_exception_message");
            toast(why == null ? "The radio did not start" : why);
            return;
        }
        if (!watcher.running()) startWatching();
        radio.connect();
        paintExtras();
    }

    private void showHowTo() {
        new AlertDialog.Builder(this)
                .setTitle("Coil how-to")
                .setMessage("Parts\n"
                        + "- USB-C to 3.5 mm headphone adapter\n"
                        + "- 3.5 mm plug with screw terminals (or a cut headphone cable)\n"
                        + "- About 15 m of thin enameled wire (30 AWG)\n"
                        + "- One 33 ohm resistor, 1/4 watt\n"
                        + "- A bolt or nail, and tape\n\n"
                        + "Steps\n"
                        + "1. Wind about 200 turns around the bolt, leaving two long ends. Tape it down.\n"
                        + "2. Sand the coating off the last 1 cm of each end.\n"
                        + "3. Join one end to the resistor.\n"
                        + "4. Connect the free resistor leg to the plug's TIP terminal.\n"
                        + "5. Connect the other coil end to the SLEEVE (ground) terminal.\n"
                        + "6. Tape any bare metal so the two sides can't touch.\n"
                        + "7. Plug it in, turn media volume up and tap Home-made coil.\n\n"
                        + "Second coil: build another the same way, with its own resistor, from the plug's RING "
                        + "terminal to SLEEVE. That needs a 3-terminal plug.\n\n"
                        + "Test: hold a small magnet near the coil and feel or hear it buzz.\n\n"
                        + "Never connect the coil to a battery, charger or wall power while it is plugged into the phone.")
                .setPositiveButton("OK", null)
                .show();
    }

    private void paint(int mode) {
        boolean on = config.has(mode);
        if (allButton != null) paintAll();
        buttons[mode].setText(Config.NAMES[mode] + (on ? "\nOn" : "\nOff"));
        buttons[mode].setTextColor(on ? Look.CREAM : 0xFFC9D9D4);
        Look.press(this, buttons[mode], on ? Look.TEAL : Look.CARD, Look.GOLD, on ? 1.5f : 0);
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
