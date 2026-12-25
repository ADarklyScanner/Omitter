package site.referralmarket.fieldplay;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import java.util.function.Consumer;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.location.GnssStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.PowerManager;
import android.os.SystemClock;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Reads every sensor the app can reach and reports sudden changes. */
final class Watcher implements SensorEventListener {
    static final int MAGNETIC = 0, LIGHT = 1, MOVE = 2, TURN = 3, PRESSURE = 4, PROXIMITY = 5,
            SOUND = 6, BLUETOOTH = 7, WIFI = 8, TEMPERATURE = 9, BT_STRENGTH = 10, WIFI_STRENGTH = 11,
            CELL = 12, SATELLITES = 13, CURRENT = 14, VOLTAGE = 15;
    private static final int ORIENTATION = 3; // Sensor.TYPE_ORIENTATION, which Android no longer wants named
    private static final int[] BASIC = {Sensor.TYPE_MAGNETIC_FIELD, Sensor.TYPE_LIGHT, Sensor.TYPE_ACCELEROMETER,
            Sensor.TYPE_GYROSCOPE, Sensor.TYPE_PRESSURE, Sensor.TYPE_PROXIMITY};

    static final class Signal {
        final String name, unit;
        final float floor;
        float value, mean, spread, before;
        boolean seen;
        long first, last, quietUntil, changedAt;
        private float peak = Float.NaN; // the biggest jump since the recorder last looked

        /** The most unusual value since last time, so a quick spike is not missed between looks. */
        float take() {
            float v = !seen ? Float.NaN : Float.isNaN(peak) ? value : peak;
            peak = Float.NaN;
            return v;
        }
        Signal(String name, String unit, float floor) { this.name = name; this.unit = unit; this.floor = floor; }

        /** Takes one reading. True when it jumped; before is then what was usual until now. */
        boolean step(float x, long t, float threshold, boolean spike) {
            value = x;
            if (!seen) {
                seen = true; mean = x; spread = 0; first = t; last = t; quietUntil = 0;
                return false;
            }
            if (Float.isNaN(peak) || Math.abs(x - mean) > Math.abs(peak - mean)) peak = x;
            float dt = Math.min(1f, (t - last) / 1000f);
            last = t;
            float off = Math.abs(x - mean);
            boolean ready = t - first > 4000 && off > threshold;
            if (spike && x > mean && ready) {
                if (t <= quietUntil) return false; // a burst must not become the new normal
                quietUntil = t + 2000;
                changedAt = t;
                before = mean;
                return true;
            }
            if (!spike && ready && t > quietUntil) {
                before = mean;
                mean = x;
                quietUntil = t + 2000;
                changedAt = t;
                return true;
            }
            float k = Math.min(1f, dt / 3f); // baseline follows over about three seconds
            mean += (x - mean) * k;
            spread += (off - spread) * k;
            return false;
        }
    }

    static final class Device {
        final String kind, address;
        String name = "", trait = "";
        int strength;
        long firstSeen, lastSeen;
        Device(String kind, String address) { this.kind = kind; this.address = address; }
    }

    /** Everything heard since watching started. */
    final Map<String, Device> found = new HashMap<>();
    Consumer<Device> arrival = d -> { };
    private long lastDiscovery;

    final List<Signal> signals = new ArrayList<>();
    private final Map<Sensor, Integer> sensorIndex = new HashMap<>();

    interface Listener { void changed(int signal, float from, float to); }

    float sensitivity = 1; // higher notices smaller changes
    final int camera, radio; // fed from outside, so they sit after the phone's own sensors
    Clips clips;
    volatile Consumer<float[]> spectrum; // set while the sound picture is showing
    private final Context context;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, Long> devices = new HashMap<>();
    private BluetoothLeScanner scanner;
    private volatile boolean running;
    private Thread microphone;
    private static final int RESCAN_MS = 5 * 60000; // Android quietly stops listening for a scan left on for long
    private boolean dark; // the screen is off
    private long rescanAt, countFrom;
    Consumer<String> news = text -> { };
    private long startedAt, lastWifiScan;
    private int strongest = -200;

    private final GnssStatus.Callback satellites = new GnssStatus.Callback() {
        @Override public void onSatelliteStatusChanged(GnssStatus s) { feed(SATELLITES, s.getSatelliteCount()); }
    };
    // empty overrides keep older phones from crashing on these callbacks
    private final LocationListener location = new LocationListener() {
        @Override public void onLocationChanged(Location l) { }
        @Override public void onProviderEnabled(String provider) { }
        @Override public void onProviderDisabled(String provider) { }
        @SuppressWarnings("deprecation")
        @Override public void onStatusChanged(String provider, int status, android.os.Bundle extras) { }
    };

    Watcher(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
        add("Magnetic field", "µT", 3);
        add("Light", "lux", 15);
        add("Movement", "m/s²", 0.15f);
        add("Rotation", "rad/s", 0.05f);
        add("Air pressure", "hPa", 0.15f);
        add("Proximity", "cm", 1);
        add("Sound level", "dB", 8);
        add("Bluetooth devices", "seen", 3);
        add("Wi-Fi networks", "seen", 3);
        add("Battery temp", "°C", 0.8f);
        add("Strongest Bluetooth", "dBm", 12);
        add("Strongest Wi-Fi", "dBm", 10);
        add("Cell signal", "dBm", 8);
        add("GPS satellites", "seen", 4);
        add("Battery current", "", 300);
        add("Battery voltage", "V", 0.08f);
        SensorManager sensors = context.getSystemService(SensorManager.class);
        for (int i = 0; i < BASIC.length; i++) {
            Sensor s = sensors.getDefaultSensor(BASIC[i]);
            if (s != null) sensorIndex.put(s, i);
        }
        // every other sensor the phone will hand over, one of each kind
        Set<Integer> types = new HashSet<>();
        for (int type : BASIC) types.add(type);
        for (Sensor s : sensors.getSensorList(Sensor.TYPE_ALL)) {
            if (s.getReportingMode() == Sensor.REPORTING_MODE_ONE_SHOT || !types.add(s.getType())) continue;
            // the old compass reading: its angles jump from 360 to 0 at north, and the magnet and rotation readings cover it
            if (s.getType() == ORIENTATION) continue;
            sensorIndex.put(s, signals.size());
            add(Rules.sensor(s.getName()), "", 1);
        }
        camera = signals.size();
        add("Camera view", "", 10);
        radio = signals.size();
        add("Radio burst", "dB", 8);
    }

    private void add(String name, String unit, float floor) { signals.add(new Signal(name, unit, floor)); }

    boolean running() { return running; }

    float threshold(int i) {
        Signal g = signals.get(i);
        float floor = g.floor;
        if (i == LIGHT) floor = Math.max(floor, g.mean * 0.2f);
        if (i > VOLTAGE && i != camera && i != radio) floor = Math.max(floor, Math.abs(g.mean) * 0.15f);
        return Rules.threshold(floor, g.spread, sensitivity);
    }

    private final ScanCallback scan = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult result) {
            devices.put(result.getDevice().getAddress(), SystemClock.elapsedRealtime());
            if (result.getRssi() != 127) strongest = Math.max(strongest, result.getRssi());
            String name = result.getScanRecord() == null ? null : result.getScanRecord().getDeviceName();
            heard("Bluetooth", result.getDevice().getAddress(), name, result.getRssi());
            trait(result);
        }

        @Override public void onScanFailed(int error) {
            if (!running || error == SCAN_FAILED_ALREADY_STARTED) return;
            rescanAt = SystemClock.elapsedRealtime() + 60000;
            news.accept("Bluetooth would not listen (error " + error + "). Trying again in a minute");
        }
    };

    /** With the screen off Android only answers scans that say what they are looking for. */
    private static List<ScanFilter> commonKinds() {
        List<ScanFilter> kinds = new ArrayList<>();
        // Apple, Samsung, Microsoft, Google, Nordic, Sony, Bose, Garmin, Xiaomi
        for (int maker : new int[]{76, 117, 6, 224, 89, 301, 158, 135, 911}) {
            kinds.add(new ScanFilter.Builder().setManufacturerData(maker, new byte[0]).build());
        }
        // Tile (two), Samsung tags, Google pairing, beacons
        for (String service : new String[]{"feed", "feec", "fd5a", "fe2c", "feaa"}) {
            ParcelUuid id = ParcelUuid.fromString("0000" + service + "-0000-1000-8000-00805f9b34fb");
            kinds.add(new ScanFilter.Builder().setServiceData(id, new byte[0]).build());
        }
        return kinds;
    }

    /** Starts listening for Bluetooth, or starts over. */
    @SuppressLint("MissingPermission")
    private void scanBluetooth() {
        long t = SystemClock.elapsedRealtime();
        rescanAt = t + RESCAN_MS;
        if (!allowed(Manifest.permission.BLUETOOTH_SCAN)) return;
        boolean before = scanner != null;
        try { if (before) scanner.stopScan(scan); } catch (IllegalStateException ignored) { }
        BluetoothAdapter adapter = context.getSystemService(BluetoothManager.class).getAdapter();
        scanner = adapter != null && adapter.isEnabled() ? adapter.getBluetoothLeScanner() : null;
        if (scanner == null) return;
        if (!before) countFrom = t;
        try {
            scanner.startScan(dark ? commonKinds() : null, new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), scan);
        } catch (IllegalStateException e) {
            scanner = null; // Bluetooth was just switched off
        }
    }

    private final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            boolean off = Intent.ACTION_SCREEN_OFF.equals(intent.getAction());
            if (!running || off == dark) return;
            dark = off;
            // the two ways of listening do not compare, so the count starts afresh instead of reporting a change
            devices.clear();
            strongest = -200;
            signals.get(BLUETOOTH).seen = signals.get(BT_STRENGTH).seen = false;
            countFrom = SystemClock.elapsedRealtime();
            rescanAt = Math.min(rescanAt, Math.max(countFrom, rescanAt - RESCAN_MS + 7000)); // Android allows 5 starts in 30 s
            news.accept((dark ? "Screen off" : "Screen on") + (scanner == null ? "" : dark
                    ? ". Bluetooth now hears only common kinds of device, so its counts do not compare with before"
                    : ". Bluetooth hears every kind of device again"));
        }
    };

    private void trait(ScanResult result) {
        Device d = found.get("Bluetooth" + result.getDevice().getAddress());
        android.bluetooth.le.ScanRecord record = result.getScanRecord();
        if (d == null || record == null || record.getManufacturerSpecificData() == null
                || record.getManufacturerSpecificData().size() == 0) return;
        String trait = Rules.trait(record.getManufacturerSpecificData().keyAt(0),
                record.getManufacturerSpecificData().valueAt(0), String.valueOf(record.getServiceUuids()));
        if (!trait.isEmpty()) d.trait = trait;
    }

    // older-style Bluetooth (many headphones and speakers) needs its own search
    private final BroadcastReceiver classic = new BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        @Override public void onReceive(Context c, Intent intent) {
            BluetoothDevice d = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (d == null) return;
            String name = allowed(Manifest.permission.BLUETOOTH_CONNECT) ? d.getName() : null;
            heard("Bluetooth", d.getAddress(), name, intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, (short) -100));
        }
    };

    private void heard(String kind, String address, String name, int strength) {
        if (!running) return;
        if (strength == 127) strength = -100;
        long t = SystemClock.elapsedRealtime();
        Device d = found.get(kind + address);
        boolean fresh = d == null;
        if (fresh) {
            d = new Device(kind, address);
            d.firstSeen = t;
            found.put(kind + address, d);
        }
        if (name != null && !name.isEmpty()) d.name = name;
        d.strength = strength;
        d.lastSeen = t;
        if (fresh) arrival.accept(d);
    }

    @SuppressLint("MissingPermission")
    void start() {
        if (running) return;
        running = true;
        startedAt = SystemClock.elapsedRealtime();
        for (Signal g : signals) { g.seen = false; g.changedAt = 0; }
        found.clear();
        lastDiscovery = 0;
        context.registerReceiver(classic, new IntentFilter(BluetoothDevice.ACTION_FOUND));
        SensorManager sensors = context.getSystemService(SensorManager.class);
        for (Sensor sensor : sensorIndex.keySet()) {
            sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME);
        }
        if (allowed(Manifest.permission.ACCESS_FINE_LOCATION)) {
            LocationManager places = context.getSystemService(LocationManager.class);
            try {
                places.registerGnssStatusCallback(satellites, handler);
                places.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, location, Looper.getMainLooper());
            } catch (IllegalArgumentException ignored) { } // no GPS on this phone
        }
        dark = !context.getSystemService(PowerManager.class).isInteractive();
        IntentFilter screens = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        screens.addAction(Intent.ACTION_SCREEN_ON);
        context.registerReceiver(screen, screens);
        scanner = null;
        countFrom = startedAt;
        scanBluetooth();
        if (allowed(Manifest.permission.RECORD_AUDIO)) listen();
        lastWifiScan = 0;
        poll.run();
    }

    @SuppressLint("MissingPermission")
    void stop() {
        if (!running) return;
        running = false;
        handler.removeCallbacks(poll);
        context.unregisterReceiver(classic);
        context.unregisterReceiver(screen);
        BluetoothAdapter bluetooth = context.getSystemService(BluetoothManager.class).getAdapter();
        if (bluetooth != null && allowed(Manifest.permission.BLUETOOTH_SCAN)) bluetooth.cancelDiscovery();
        context.getSystemService(SensorManager.class).unregisterListener(this);
        try { if (scanner != null) scanner.stopScan(scan); } catch (IllegalStateException ignored) { }
        devices.clear();
        LocationManager places = context.getSystemService(LocationManager.class);
        places.unregisterGnssStatusCallback(satellites);
        places.removeUpdates(location);
        if (microphone != null) {
            try { microphone.join(500); } catch (InterruptedException ignored) { }
            microphone = null;
        }
    }

    private boolean allowed(String permission) {
        return Compat.granted(context, permission);
    }

    @SuppressLint("MissingPermission")
    private void listen() {
        int rate = 44100;
        int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord record = new AudioRecord(MediaRecorder.AudioSource.UNPROCESSED, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 8192));
        if (record.getState() != AudioRecord.STATE_INITIALIZED) { // not every phone offers raw sound
            record.release();
            record = new AudioRecord(MediaRecorder.AudioSource.MIC, rate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 8192));
            if (record.getState() != AudioRecord.STATE_INITIALIZED) { record.release(); return; }
        }
        final AudioRecord mic = record;
        microphone = new Thread(() -> {
            short[] buf = new short[4096]; // about a tenth of a second; only the loudness is kept
            mic.startRecording();
            while (running) {
                int n = mic.read(buf, 0, buf.length);
                if (n <= 0) break;
                if (clips != null) clips.add(buf, n);
                Consumer<float[]> picture = spectrum;
                for (int from = 0; picture != null && from + Fft.SIZE <= n; from += Fft.SIZE) {
                    float[] loudness = Fft.loudness(buf, from);
                    handler.post(() -> picture.accept(loudness));
                }
                double sum = 0;
                for (int i = 0; i < n; i++) sum += (double) buf[i] * buf[i];
                float db = (float) (20 * Math.log10(Math.sqrt(sum / n) + 1));
                handler.post(() -> feed(SOUND, db));
            }
            mic.release();
        });
        microphone.start();
    }

    private final Runnable poll = new Runnable() {
        @SuppressLint("MissingPermission")
        @Override public void run() {
            long t = SystemClock.elapsedRealtime();
            if (t >= rescanAt) scanBluetooth();
            if (scanner != null) {
                int lately = dark ? 30000 : 10000; // Android listens less often with the screen off
                devices.values().removeIf(when -> t - when > lately);
                if (t - countFrom > lately) feed(BLUETOOTH, devices.size());
                if (strongest > -200) { feed(BT_STRENGTH, strongest); strongest = -200; }
            }
            BluetoothAdapter bluetooth = context.getSystemService(BluetoothManager.class).getAdapter();
            if (bluetooth != null && bluetooth.isEnabled() && allowed(Manifest.permission.BLUETOOTH_SCAN)
                    && t - lastDiscovery > 30000) {
                bluetooth.startDiscovery();
                lastDiscovery = t;
            }
            if (allowed(Manifest.permission.ACCESS_FINE_LOCATION)) {
                WifiManager wifi = context.getApplicationContext().getSystemService(WifiManager.class);
                // Android limits scans unless "Wi-Fi scan throttling" is off in Developer options
                long gap = Build.VERSION.SDK_INT >= 30 && !wifi.isScanThrottleEnabled() ? 5000 : 31000;
                if (t - lastWifiScan > gap) { wifi.startScan(); lastWifiScan = t; }
                if (t - startedAt > 3000) {
                    List<android.net.wifi.ScanResult> nets = wifi.getScanResults();
                                        int best = -200;
                    for (android.net.wifi.ScanResult r : nets) {
                        best = Math.max(best, r.level);
                        heard("Wi-Fi", r.BSSID, r.SSID, r.level);
                    }
                    int networks = 0;
                    for (Device d : Watcher.this.found.values()) {
                        if (d.kind.equals("Wi-Fi") && t - d.lastSeen < 60000) networks++;
                    }
                    if (t - startedAt > 40000) feed(WIFI, networks);
                    if (best > -200) feed(WIFI_STRENGTH, best);
                }
            }
            Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery != null) {
                feed(TEMPERATURE, battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f);
                feed(VOLTAGE, battery.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000f);
            }
            int current = context.getSystemService(BatteryManager.class)
                    .getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW);
            if (current != Integer.MIN_VALUE) feed(CURRENT, Math.abs(current) > 20000 ? current / 1000f : current);
            if (Build.VERSION.SDK_INT >= 29) {
                SignalStrength cell = context.getSystemService(TelephonyManager.class).getSignalStrength();
                if (cell != null && !cell.getCellSignalStrengths().isEmpty()) {
                    int dbm = cell.getCellSignalStrengths().get(0).getDbm();
                    if (dbm != Integer.MAX_VALUE) feed(CELL, dbm);
                }
            }
            handler.postDelayed(this, 1000);
        }
    };

    /** A reading from the camera or the radio receiver. */
    void external(int i, float x) { feed(i, x); }

    private void feed(int i, float x) {
        if (!running || Float.isNaN(x) || Float.isInfinite(x)) return;
        Signal g = signals.get(i);
        if (g.step(x, SystemClock.elapsedRealtime(), threshold(i), i == camera || i == radio)) {
            listener.changed(i, g.before, x);
        }
    }

    @Override public void onSensorChanged(SensorEvent e) {
        Integer i = sensorIndex.get(e.sensor);
        if (i == null || e.values.length == 0) return;
        float[] v = e.values;
        float length = v.length >= 3 ? (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) : v[0];
        feed(i, length);
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
}
