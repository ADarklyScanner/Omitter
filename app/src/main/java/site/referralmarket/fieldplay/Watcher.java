package site.referralmarket.fieldplay;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.HashMap;
import java.util.Map;

/** Reads every sensor the app can reach and reports sudden changes. */
final class Watcher implements SensorEventListener {
    static final String[] NAMES = {"Magnetic field", "Light", "Movement", "Rotation", "Air pressure",
            "Proximity", "Sound level", "Bluetooth devices", "Wi-Fi networks", "Battery temperature"};
    static final String[] UNITS = {"µT", "lux", "m/s²", "rad/s", "hPa", "cm", "dB", "seen", "seen", "°C"};
    private static final float[] FLOOR = {3, 15, 0.15f, 0.05f, 0.15f, 1, 8, 3, 3, 0.8f};
    static final int MAGNETIC = 0, LIGHT = 1, MOVE = 2, TURN = 3, PRESSURE = 4, PROXIMITY = 5,
            SOUND = 6, BLUETOOTH = 7, WIFI = 8, TEMPERATURE = 9;

    interface Listener { void changed(int signal, float from, float to); }

    final float[] value = new float[NAMES.length];
    final boolean[] seen = new boolean[NAMES.length];
    float sensitivity = 1; // higher notices smaller changes
    private final float[] mean = new float[NAMES.length], spread = new float[NAMES.length];
    private final long[] first = new long[NAMES.length], quietUntil = new long[NAMES.length], last = new long[NAMES.length];
    private final Context context;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, Long> devices = new HashMap<>();
    private BluetoothLeScanner scanner;
    private volatile boolean running;
    private Thread microphone;
    private long startedAt, lastWifiScan;

    Watcher(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
    }

    boolean running() { return running; }

    float threshold(int signal) {
        float floor = FLOOR[signal];
        if (signal == LIGHT) floor = Math.max(floor, mean[signal] * 0.2f);
        return Math.max(floor, spread[signal] * 6) / sensitivity;
    }

    private final ScanCallback scan = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult result) {
            devices.put(result.getDevice().getAddress(), SystemClock.elapsedRealtime());
        }
    };

    @SuppressLint("MissingPermission")
    void start() {
        if (running) return;
        running = true;
        startedAt = SystemClock.elapsedRealtime();
        for (int i = 0; i < NAMES.length; i++) { seen[i] = false; }
        SensorManager sensors = context.getSystemService(SensorManager.class);
        int[] types = {Sensor.TYPE_MAGNETIC_FIELD, Sensor.TYPE_LIGHT, Sensor.TYPE_ACCELEROMETER,
                Sensor.TYPE_GYROSCOPE, Sensor.TYPE_PRESSURE, Sensor.TYPE_PROXIMITY};
        for (int type : types) {
            Sensor s = sensors.getDefaultSensor(type);
            if (s != null) sensors.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME);
        }
        if (allowed(Manifest.permission.BLUETOOTH_SCAN)) {
            BluetoothAdapter adapter = context.getSystemService(BluetoothManager.class).getAdapter();
            scanner = adapter != null && adapter.isEnabled() ? adapter.getBluetoothLeScanner() : null;
            if (scanner != null) scanner.startScan(scan);
        }
        if (allowed(Manifest.permission.RECORD_AUDIO)) listen();
        lastWifiScan = 0;
        poll.run();
    }

    @SuppressLint("MissingPermission")
    void stop() {
        if (!running) return;
        running = false;
        handler.removeCallbacks(poll);
        context.getSystemService(SensorManager.class).unregisterListener(this);
        try { if (scanner != null) scanner.stopScan(scan); } catch (IllegalStateException ignored) { }
        devices.clear();
        if (microphone != null) {
            try { microphone.join(500); } catch (InterruptedException ignored) { }
            microphone = null;
        }
    }

    private boolean allowed(String permission) {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    @SuppressLint("MissingPermission")
    private void listen() {
        int rate = 44100;
        int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord record = new AudioRecord(MediaRecorder.AudioSource.UNPROCESSED, rate,
                AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 8192));
        if (record.getState() != AudioRecord.STATE_INITIALIZED) { record.release(); return; }
        microphone = new Thread(() -> {
            short[] buf = new short[4096]; // about a tenth of a second; only the loudness is kept
            record.startRecording();
            while (running) {
                int n = record.read(buf, 0, buf.length);
                if (n <= 0) break;
                double sum = 0;
                for (int i = 0; i < n; i++) sum += (double) buf[i] * buf[i];
                float db = (float) (20 * Math.log10(Math.sqrt(sum / n) + 1));
                handler.post(() -> feed(SOUND, db));
            }
            record.release();
        });
        microphone.start();
    }

    private final Runnable poll = new Runnable() {
        @SuppressLint("MissingPermission")
        @Override public void run() {
            long t = SystemClock.elapsedRealtime();
            if (scanner != null) {
                devices.values().removeIf(when -> t - when > 10000);
                if (t - startedAt > 10000) feed(BLUETOOTH, devices.size());
            }
            if (allowed(Manifest.permission.ACCESS_FINE_LOCATION)) {
                WifiManager wifi = context.getApplicationContext().getSystemService(WifiManager.class);
                if (t - lastWifiScan > 31000) { wifi.startScan(); lastWifiScan = t; } // Android limits scans
                if (t - startedAt > 3000) feed(WIFI, wifi.getScanResults().size());
            }
            Intent battery = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (battery != null) feed(TEMPERATURE, battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f);
            handler.postDelayed(this, 1000);
        }
    };

    private void feed(int i, float x) {
        if (!running) return;
        long t = SystemClock.elapsedRealtime();
        value[i] = x;
        if (!seen[i]) {
            seen[i] = true; mean[i] = x; spread[i] = 0; first[i] = t; last[i] = t; quietUntil[i] = 0;
            return;
        }
        float dt = Math.min(1f, (t - last[i]) / 1000f);
        last[i] = t;
        float off = Math.abs(x - mean[i]);
        if (t - first[i] > 4000 && t > quietUntil[i] && off > threshold(i)) {
            float before = mean[i];
            mean[i] = x;
            quietUntil[i] = t + 2000;
            listener.changed(i, before, x);
            return;
        }
        float k = Math.min(1f, dt / 3f); // baseline follows over about three seconds
        mean[i] += (x - mean[i]) * k;
        spread[i] += (off - spread[i]) * k;
    }

    @Override public void onSensorChanged(SensorEvent e) {
        float[] v = e.values;
        float length = v.length >= 3 ? (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) : v[0];
        switch (e.sensor.getType()) {
            case Sensor.TYPE_MAGNETIC_FIELD: feed(MAGNETIC, length); break;
            case Sensor.TYPE_LIGHT: feed(LIGHT, v[0]); break;
            case Sensor.TYPE_ACCELEROMETER: feed(MOVE, length); break;
            case Sensor.TYPE_GYROSCOPE: feed(TURN, length); break;
            case Sensor.TYPE_PRESSURE: feed(PRESSURE, v[0]); break;
            case Sensor.TYPE_PROXIMITY: feed(PROXIMITY, v[0]); break;
            default: break;
        }
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
}
