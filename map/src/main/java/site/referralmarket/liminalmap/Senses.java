package site.referralmarket.liminalmap;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.LocationManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.ParcelUuid;
import android.os.PowerManager;
import android.os.SystemClock;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Everything the phone can sense on a walk, written down one line at a time. Runs on the map's own thread. */
final class Senses implements SensorEventListener {
    interface Listener { void line(String line); void state(boolean deaf, boolean pocket, boolean unsure); }

    volatile boolean works = true;
    volatile float[] held; // where the charging end points and the camera side faces, for Hold
    volatile String wifiTrouble = "", bluetoothTrouble = "";
    private final Context context;
    private final Handler handler;
    private final Listener listener;
    private final SensorManager sensors;
    private final Ears ears;
    private final Eye eye; // or null
    private volatile boolean hidden; // the app is not on screen
    volatile boolean seeing;
    volatile String eyeTrouble = "";
    private volatile boolean waiting; // for the camera to find its place, so the walk is followed from its first step
    private long waitUntil, eyeSaid;
    private float eyeX, eyeY; // and from its idea of here, once it has been lost
    private float[] lastPlace = {0, 0, 0};
    private boolean regained;
    private double eyeTurn; // from the camera's idea of ahead to the turn sensor's
    private double swing;   // what the turn sensor has drifted since
    private boolean swung;
    private final Walker walker;
    private long started;
    private boolean on, deaf, pocket, unsure, near, dark;
    private long changeAt = -1; // since when hand or pocket has looked different

    private final float[] turn = new float[9];
    private boolean turned;
    private float[] aim = {1, 0, 0};
    private static final int PAST = 256;
    private final long[] when = new long[PAST];
    private final float[][] aims = new float[PAST][];
    private int next;

    private double fieldSum, upSum, humSum;
    private int fields, hums, humCount;
    private final float[][] lately = new float[2][];
    private long magneticAt, humFrom;

    private double height, base = Double.NaN, floor, saidFloor, slow;
    private long pressureAt, stillSince, steppedAt = Long.MIN_VALUE / 2;
    private boolean climbing;

    private BluetoothLeScanner scanner;
    private long scanAt, wifiAt, cellAt;
    private boolean refused;
    private int scans, answers;
    private final Map<String, Long> said = new HashMap<>();
    private PowerManager.WakeLock nearLock;

    Senses(Context context, Handler handler, int chirps, boolean camera, Listener listener) {
        this.context = context;
        this.handler = handler;
        this.listener = listener;
        sensors = context.getSystemService(SensorManager.class);
        walker = new Walker((ms, heading, length) -> { steppedAt = ms; if (!waiting) listener.line(Mapper.step(ms - started, heading, length)); });
        ears = new Ears(context, chirps, new Ears.Listener() {
            @Override public void ping(long ms, double quiet, double high, byte[] profile) { handler.post(() -> heard(ms, quiet, high, profile)); }
            @Override public void deaf(boolean is) { handler.post(() -> { deaf = is; tell(); }); }
            @Override public void other(long ms, double after) {
                Pairing p = Pairing.current;
                if (p != null) p.apart(after, ms);
            }
            @Override public void chose(Chirp c) {
                Pairing p = Pairing.current;
                if (p == null || p.stays) return;
                p.use(c);
                ears.answer(c == null ? null : Ranging.answer(c));
            }
        });
        eye = !camera ? null : new Eye(context, new Eye.Listener() {
            @Override public void pose(long ms, float[] place, float[] to) { handler.post(() -> placed(ms, place, to)); }
            @Override public void points(long ms, float[] points) { handler.post(() -> { if (on && swung) listener.line(Mapper.shape(ms - started, ahead(points))); }); }
            @Override public void state(boolean sees, String trouble) {
                if (seeing && !sees) handler.post(() -> { if (on && swung && !pocket && !hidden) lost(); });
                seeing = sees;
                eyeTrouble = trouble;
            }
        });
    }

    volatile boolean astray; // the camera had its place and lost it

    /** Said with a buzz, because nobody is looking at the screen while they walk. */
    private void lost() {
        astray = regained = true;
        android.os.Vibrator v = context.getSystemService(android.os.Vibrator.class);
        if (v != null && v.hasVibrator()) v.vibrate(android.os.VibrationEffect.createWaveform(new long[]{0, 120, 90, 120}, -1));
    }

    private void tell() { listener.state(deaf, pocket, unsure); }

    private boolean listen(int type, int micros) {
        Sensor s = sensors.getDefaultSensor(type);
        return s != null && sensors.registerListener(this, s, micros, handler);
    }

    void start(long at) {
        started = at;
        on = true;
        works = listen(Sensor.TYPE_GAME_ROTATION_VECTOR, 10000) || listen(Sensor.TYPE_ROTATION_VECTOR, 10000);
        works &= listen(Sensor.TYPE_ACCELEROMETER, 10000);
        if (!listen(Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED, 5000)) listen(Sensor.TYPE_MAGNETIC_FIELD, 5000); // as fast as Android gives without asking, to catch the flicker of house current
        listen(Sensor.TYPE_PRESSURE, 100000);
        listen(Sensor.TYPE_PROXIMITY, 200000);
        PowerManager power = context.getSystemService(PowerManager.class);
        dark = !power.isInteractive();
        if (power.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) { // so cloth can't press buttons
            nearLock = power.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "liminalmap:near");
            nearLock.acquire(4 * 60 * 60 * 1000L);
        }
        IntentFilter wanted = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        wanted.addAction(Intent.ACTION_SCREEN_ON);
        wanted.addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
        context.registerReceiver(news, wanted, null, handler);
        listener.line(Mapper.pocket(0, false));
        if (eye != null) {
            waiting = true;
            waitUntil = SystemClock.elapsedRealtime() + 15000; // then it goes on without
            eye.rest(hidden);
            eye.start();
        }
        Pairing p = Pairing.current;
        if (p != null && !p.stays) {
            p.hush(); // the link-up chirps stop; this walk's take over
            p.tell(new Pairing.Listener() {
                @Override public void apart(double metres) {
                    handler.post(() -> { if (on && !pocket && !waiting) listener.line(Mapper.apart(now(), metres)); });
                }
                @Override public void roughly(double metres) {
                    handler.post(() -> { if (on && !waiting) listener.line(Mapper.roughly(now(), metres)); });
                }
                @Override public void stayed(double magnetic, double sound) {
                    handler.post(() -> { if (on && !waiting) listener.line(Mapper.stayed(now(), magnetic, sound)); });
                }
            });
        }
        ears.start();
        poll.run();
    }

    void stop() {
        if (!on) return;
        on = false;
        handler.removeCallbacks(poll);
        ears.stop();
        Pairing p = Pairing.current;
        if (p != null && !p.stays) {
            p.tell(null);
            p.use(null);
        }
        if (eye != null) eye.stop();
        sensors.unregisterListener(this);
        context.unregisterReceiver(news);
        scan(false);
        if (nearLock != null && nearLock.isHeld()) nearLock.release();
    }

    /** For the end of the file, so an odd map can be looked into. */
    String about() {
        double seconds = Math.max(1, (magneticAt - humFrom) / 1000.0);
        return "magnetic " + Math.round(humCount / seconds) + " a second\t" + ears.about + "\twifi scans " + scans + ", answers " + answers + ", " + wifiTrouble + "\tbluetooth " + bluetoothTrouble + "\tother phone wifi " + (Pairing.current == null ? "none" : Pairing.current.wifiAbout()) + "\tcamera " + (eye == null ? "off" : swung ? "used" : "never found its place: " + eyeTrouble);
    }

    void hide(boolean is) {
        hidden = is;
        if (eye != null) handler.post(() -> eye.rest(hidden || pocket));
    }

    boolean waiting() { return waiting; }

    boolean usesCamera() { return eye != null; }

    String trying() { return ears.trying; }

    boolean blind() { return eye != null && eye.blind; }

    private float[] ahead(float[] v) {
        float c = (float) Math.cos(eyeTurn), s = (float) Math.sin(eyeTurn);
        float[] out = v.clone();
        for (int i = 0; i + 2 < v.length; i += 3) {
            out[i] = v[i] * c - v[i + 1] * s + eyeX;
            out[i + 1] = v[i] * s + v[i + 1] * c + eyeY;
        }
        return out;
    }

    /** Where the camera says the phone is. It takes over the walk's directions once, then keeps them from drifting. */
    private void placed(long ms, float[] place, float[] to) {
        if (!on || pocket) return;
        float[] mine = aimAt(ms);
        if (mine != null && Math.hypot(mine[0], mine[1]) > 0.3 && Math.hypot(to[0], to[1]) > 0.3) {
            double off = Math.IEEEremainder(Math.atan2(to[1], to[0]) + eyeTurn - Math.atan2(mine[1], mine[0]), 2 * Math.PI);
            if (regained) { // back after being lost: if it came back turned, it came back in the wrong place too
                regained = false;
                float[] now = ahead(place);
                listener.line(String.format(java.util.Locale.US, "B\t%d\tlost\t%.0f\t%.2f\t%.2f\t%.2f", ms - started, Math.toDegrees(off), now[0] - lastPlace[0], now[1] - lastPlace[1], now[2] - lastPlace[2]));
                if (Math.abs(off) > Math.toRadians(8)) {
                    eyeTurn -= off;
                    off = 0;
                    eyeX = eyeY = 0;
                    now = ahead(place);
                    eyeX = lastPlace[0] - now[0]; // go on from where it was last sure
                    eyeY = lastPlace[1] - now[1];
                }
            }
            if (swung) swing += off * 0.05; else eyeTurn = -off;
            swung = true;
            waiting = false;
        }
        if (!swung || ms - eyeSaid < 100) return;
        eyeSaid = ms;
        float[] at = lastPlace = ahead(place);
        listener.line(Mapper.camera(ms - started, at[0], at[1], at[2]));
    }

    private float[] aimAt(long ms) {
        float[] best = null;
        long off = Long.MAX_VALUE;
        for (int i = 0; i < PAST; i++) {
            if (aims[i] != null && Math.abs(when[i] - ms) < off) { off = Math.abs(when[i] - ms); best = aims[i]; }
        }
        return best;
    }

    private long now() { return SystemClock.elapsedRealtime() - started; }

    private void heard(long ms, double quiet, double high, byte[] profile) {
        if (!on || pocket || waiting) return;
        float[] best = aimAt(ms); // where it pointed when that chirp went out
        if (best != null) listener.line(Mapper.ping(ms - started, best, quiet, high, profile));
    }

    @Override public void onSensorChanged(SensorEvent e) {
        if (!on) return;
        long ms = e.timestamp / 1000000;
        if (Math.abs(ms - SystemClock.elapsedRealtime()) > 5000) ms = SystemClock.elapsedRealtime(); // some phones count from elsewhere
        float[] v = e.values;
        switch (e.sensor.getType()) {
            case Sensor.TYPE_GAME_ROTATION_VECTOR:
            case Sensor.TYPE_ROTATION_VECTOR:
                SensorManager.getRotationMatrixFromVector(turn, v);
                if (swing != 0) swing();
                turned = true;
                aim = new float[]{-turn[1], -turn[4], -turn[7]};
                held = new float[]{-turn[1], -turn[4], -turn[7], -turn[2], -turn[5], -turn[8]};
                when[next] = ms;
                aims[next] = aim;
                next = (next + 1) % PAST;
                walker.rotation(ms, turn);
                break;
            case Sensor.TYPE_ACCELEROMETER:
                if (!turned) break;
                double up = turn[6] * v[0] + turn[7] * v[1] + turn[8] * v[2];
                walker.accel(ms, up);
                shake(ms, turn[0] * v[0] + turn[1] * v[1] + turn[2] * v[2], turn[3] * v[0] + turn[4] * v[1] + turn[5] * v[2], up);
                break;
            case Sensor.TYPE_MAGNETIC_FIELD: magnetic(ms, v); break;
            case Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED:
                float[] field = steady.take(v, e.accuracy);
                if (steady.news) listener.line(String.format(java.util.Locale.US, "B\t%d\t%.1f\t%.1f\t%.1f\t%d", ms - started, v[3], v[4], v[5], e.accuracy));
                magnetic(ms, field);
                break;
            case Sensor.TYPE_PRESSURE: pressure(ms, v[0]); break;
            case Sensor.TYPE_PROXIMITY:
                near = v[0] < Math.min(5, e.sensor.getMaximumRange());
                break;
            default:
        }
    }

    private final Steady steady = new Steady();
    private final StringBuilder shaken = new StringBuilder();
    private long shakeAt, shakeFrom;
    private double sumX, sumY, sumUp;
    private int sums;

    /** Keeps the raw shaking, 25 times a second, so step counting can be checked against real walks later. */
    private void shake(long ms, double x, double y, double up) {
        sumX += x; sumY += y; sumUp += up; sums++;
        if (ms - shakeAt < 38) return;
        shakeAt = ms;
        if (shaken.length() == 0) shakeFrom = ms;
        shaken.append(Math.round(sumX / sums * 50)).append(' ').append(Math.round(sumY / sums * 50)).append(' ')
                .append(Math.round((sumUp / sums - 9.81) * 50)).append(' ').append(ms - shakeFrom).append(',');
        sumX = sumY = sumUp = 0;
        sums = 0;
        if (ms - shakeFrom < 1000) return;
        listener.line("A\t" + (shakeFrom - started) + "\t" + shaken);
        shaken.setLength(0);
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) {
        if (sensor.getType() != Sensor.TYPE_MAGNETIC_FIELD && sensor.getType() != Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED) return;
        unsure = accuracy == SensorManager.SENSOR_STATUS_UNRELIABLE;
        tell();
    }

    private void swing() {
        float c = (float) Math.cos(swing), s = (float) Math.sin(swing);
        for (int i = 0; i < 3; i++) {
            float x = turn[i], y = turn[3 + i];
            turn[i] = x * c - y * s;
            turn[3 + i] = x * s + y * c;
        }
    }

    private void magnetic(long ms, float[] v) {
        if (humCount++ == 0) humFrom = magneticAt = ms;
        fieldSum += Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        upSum += turn[6] * v[0] + turn[7] * v[1] + turn[8] * v[2];
        fields++;
        float[] one = lately[1], two = lately[0];
        if (two != null) { // turning the phone changes readings slowly; what flips from one to the next is current
            for (int i = 0; i < 3; i++) { double d = (v[i] - 2 * one[i] + two[i]) / 4; humSum += d * d; }
            hums++;
        }
        lately[0] = one;
        lately[1] = v.clone();
        if (ms - magneticAt < 250 || !turned || waiting) return;
        listener.line(Mapper.magnet(ms - started, aim, fieldSum / fields, upSum / fields, hums == 0 ? 0 : Math.sqrt(humSum / hums)));
        fieldSum = upSum = humSum = 0;
        fields = hums = 0;
        magneticAt = ms;
    }

    /** Only a real change of floor counts; doors, weather and a squeeze of the phone move the pressure too. So it takes steps. */
    private void pressure(long ms, float hpa) {
        double h = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, hpa);
        double dt = pressureAt == 0 ? 0 : Math.min(1, (ms - pressureAt) / 1000.0);
        pressureAt = ms;
        if (Double.isNaN(base)) { base = height = slow = h; return; }
        height += (h - height) * dt / 1.5;
        slow += (height - slow) * dt / 3;
        double off = height - base - floor;
        if (!climbing) {
            if (Math.abs(off) > 1.2 && ms - steppedAt < 2500) { climbing = true; stillSince = ms; }
            else base += off * dt / 15;
        } else {
            floor += off;
            if (Math.abs(height - slow) > 0.25) stillSince = ms;
            if (ms - stillSince > 4000) climbing = false;
        }
        if (Math.abs(floor - saidFloor) > 0.15) { saidFloor = floor; listener.line(Mapper.floor(ms - started, floor)); }
    }

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!on) return;
            long t = SystemClock.elapsedRealtime();
            boolean in = near || dark;
            if (in == pocket) changeAt = -1;
            else if (changeAt < 0) changeAt = t;
            else if (t - changeAt >= 1000) {
                pocket = in;
                changeAt = -1;
                walker.pocket(in, t);
                ears.rest(in);
                if (eye != null) eye.rest(hidden || in);
                if (in) waiting = false;
                listener.line(Mapper.pocket(now(), in));
                tell();
            }
            if (waiting && t > waitUntil) waiting = false;
            if (t > scanAt) scan(true);
            wifi(t);
            cell(t);
            handler.postDelayed(this, 250);
        }
    };

    private final BroadcastReceiver news = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            if (!on) return;
            if (WifiManager.SCAN_RESULTS_AVAILABLE_ACTION.equals(intent.getAction())) { networks(); return; }
            dark = Intent.ACTION_SCREEN_OFF.equals(intent.getAction());
            scanAt = Math.max(scanAt - 5 * 60000 + 7000, SystemClock.elapsedRealtime() + 500); // Android allows 5 starts in 30 s
        }
    };

    private final ScanCallback found = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) {
            if (r.getRssi() >= 0 || r.getRssi() < -120) return;
            String name = r.getScanRecord() == null ? null : r.getScanRecord().getDeviceName(), address = r.getDevice().getAddress();
            int strength = r.getRssi();
            handler.post(() -> say(Signals.BLUETOOTH, address, strength, name, 1500));
        }
    };

    private void say(String kind, String address, int strength, String name, int apart) {
        long t = now();
        Long last = said.get(address);
        if (!on || waiting || last != null && t - last < apart) return;
        said.put(address, t);
        listener.line(Mapper.device(t, kind, address, strength, name));
    }

    /** With the screen off Android only answers scans that say what they are looking for. */
    private static List<ScanFilter> commonKinds() {
        List<ScanFilter> kinds = new ArrayList<>();
        for (int maker : new int[]{76, 117, 6, 224, 89, 301, 158, 135, 911}) { // Apple, Samsung, Microsoft, Google, Nordic, Sony, Bose, Garmin, Xiaomi
            kinds.add(new ScanFilter.Builder().setManufacturerData(maker, new byte[0]).build());
        }
        for (String service : new String[]{"feed", "feec", "fd5a", "fe2c", "feaa"}) { // Tile, Samsung tags, Google pairing, beacons
            kinds.add(new ScanFilter.Builder().setServiceData(ParcelUuid.fromString("0000" + service + "-0000-1000-8000-00805f9b34fb"), new byte[0]).build());
        }
        return kinds;
    }

    @SuppressLint("MissingPermission")
    private void scan(boolean go) {
        scanAt = SystemClock.elapsedRealtime() + 5 * 60000; // Android quietly stops listening for a scan left on for long
        if (!Phone.granted(context, Manifest.permission.BLUETOOTH_SCAN)) { bluetoothTrouble = "needs nearby devices allowed"; return; }
        try {
            if (scanner != null) scanner.stopScan(found);
            scanner = null;
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            bluetoothTrouble = adapter == null || !adapter.isEnabled() ? "Bluetooth is off" : "";
            if (!go || adapter == null || !adapter.isEnabled()) return;
            scanner = adapter.getBluetoothLeScanner();
            if (scanner != null) scanner.startScan(dark ? commonKinds() : null,
                    new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), found);
        } catch (IllegalStateException | SecurityException e) {
            scanner = null; // switched off just now
        }
    }

    @SuppressWarnings("deprecation")
    private void wifi(long t) {
        if (!Phone.granted(context, Manifest.permission.ACCESS_FINE_LOCATION)) { wifiTrouble = "needs precise location allowed"; return; }
        WifiManager wifi = context.getSystemService(WifiManager.class);
        if (wifi == null) { wifiTrouble = "none on this phone"; return; }
        LocationManager places = context.getSystemService(LocationManager.class);
        if (Build.VERSION.SDK_INT >= 28 && places != null && !places.isLocationEnabled()) wifiTrouble = "location is off";
        else if (!wifi.isWifiEnabled() && !wifi.isScanAlwaysAvailable()) wifiTrouble = "Wi-Fi is off";
        else wifiTrouble = refused ? "waiting, Android limits scans" : "";
        // Android limits this unless "Wi-Fi scan throttling" is off in Developer options
        long gap = Build.VERSION.SDK_INT >= 30 && !wifi.isScanThrottleEnabled() ? 4000 : 31000;
        if (t - wifiAt > gap) { wifiAt = t; refused = !wifi.startScan(); scans++; }
    }

    @SuppressLint("MissingPermission")
    private void networks() {
        if (!Phone.granted(context, Manifest.permission.ACCESS_FINE_LOCATION)) return;
        answers++;
        long micros = SystemClock.elapsedRealtime() * 1000;
        for (android.net.wifi.ScanResult r : context.getSystemService(WifiManager.class).getScanResults()) {
            if (micros - r.timestamp < 6000000L) say(Signals.WIFI, r.BSSID, r.level, r.SSID, 1000);
        }
    }

    private void cell(long t) {
        if (Build.VERSION.SDK_INT < 29 || t - cellAt < 2000) return;
        cellAt = t;
        TelephonyManager phone = context.getSystemService(TelephonyManager.class);
        SignalStrength s = phone == null ? null : phone.getSignalStrength();
        if (s == null || s.getCellSignalStrengths().isEmpty()) return;
        int dbm = s.getCellSignalStrengths().get(0).getDbm();
        if (dbm < 0 && dbm > -200) say(Signals.CELL, "cell", dbm, "Cell signal", 0);
    }
}
