package site.referralmarket.fieldplay;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import java.util.function.Consumer;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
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
import android.os.PowerManager;
import android.os.SystemClock;
import android.telephony.SignalStrength;
import android.telephony.TelephonyManager;

import site.referralmarket.liminalmap.Air;
import site.referralmarket.liminalmap.Mic;
import site.referralmarket.liminalmap.Walks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** Reads every sensor the app can reach and reports sudden changes. */
final class Watcher implements SensorEventListener {
    static final int MAGNETIC = 0, LIGHT = 1, MOVE = 2, TURN = 3, PRESSURE = 4, PROXIMITY = 5,
            SOUND = 6, BLUETOOTH = 7, WIFI = 8, TEMPERATURE = 9, BT_STRENGTH = 10, WIFI_STRENGTH = 11,
            CELL = 12, SATELLITES = 13, CURRENT = 14, VOLTAGE = 15;
    private static final int ORIENTATION = 3; // Sensor.TYPE_ORIENTATION, which Android no longer wants named
    private static final int[] BASIC = {Sensor.TYPE_MAGNETIC_FIELD, Sensor.TYPE_LIGHT, Sensor.TYPE_ACCELEROMETER,
            Sensor.TYPE_GYROSCOPE, Sensor.TYPE_PRESSURE, Sensor.TYPE_PROXIMITY};
    // gravity, the motion without it, the three kinds of which-way-is-up, and the uncorrected magnet, gyroscope and motion
    private static final int[] COPIES = {9, 10, 11, 15, 20, 14, 16, 35};

    static final class Signal {
        final String name, unit;
        final float floor;
        float value, mean, spread, before;
        boolean seen;
        long first, last, quietUntil, changedAt;
        private float peak = Float.NaN; // the biggest jump since the recorder last looked
        float normal; // how much it usually wavers while the phone is doing what it is doing now
        private float swing; // the widest it has strayed from usual since last asked

        /** How hard it has been shaking, which a buzz changes even when the middle stays put. */
        float swung() {
            float s = swing;
            swing = 0;
            return s;
        }
        String off = ""; // why there is nothing to read just now

        /** What is usual has changed, as on getting into a car, so what it reads now is the new start. */
        void rebase(long t) {
            if (!seen) return;
            mean = value;
            spread = 0;
            first = t;
        }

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
            swing = Math.max(swing, off);
            boolean ready = t - first > 4000 && off > threshold;
            if (off <= threshold) normal += (off - normal) * Math.min(1f, dt / 300f); // learned over minutes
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
        int strength, best = -200, times;
        int mhz; // Wi-Fi only: where on the band it is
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
    private static final float TURNING = 0.3f; // rad/s: a phone on a table reads far less, one in a hand more
    long turnedAt = -60_000; // when the phone was last turning, so what its own movement did can be set aside
    volatile Consumer<float[]> spectrum; // set while the sound picture is showing
    private final Context context;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, Long> devices = new HashMap<>();
    private volatile boolean running;
    private Thread microphone;
    private boolean dark; // the screen is off
    private long countFrom;
    Consumer<String> news = text -> { };
    private long startedAt;
    private int strongest = -200;
    private static final float MAGNET = 100; // µT; the earth's own field is under 70
    private static final int SEARCH_MS = 30_000;
    private static final long WIFI_OLD_MS = 90_000; // Android may only look twice a minute, or less
    private long magnetSince, wifiFrom, wifiSeenAt;
    private boolean magnetClose;
    final Motion motion = new Motion();
    BooleanSupplier buzzing = () -> false; // the phone's own motor is running, so its shaking is not steps
    private String kind = Motion.STILL; // what the normal levels in use belong to

    private final GnssStatus.Callback satellites = new GnssStatus.Callback() {
        @Override public void onSatelliteStatusChanged(GnssStatus s) { feed(SATELLITES, s.getSatelliteCount()); }
    };
    // empty overrides keep older phones from crashing on these callbacks
    private final LocationListener location = new LocationListener() {
        @Override public void onLocationChanged(Location l) {
            if (l.hasSpeed()) motion.speed(SystemClock.elapsedRealtime(), l.getSpeed(), l.hasAccuracy() ? l.getAccuracy() : 0);
        }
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
        add("Strongest Wi-Fi", "dBm", 14);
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
            if (copy(s) || handling(s)) continue; // one jolt is one thing, not six, and your hand isn't news
            sensorIndex.put(s, signals.size());
            add(Rules.sensor(s.getName()), "", 1);
        }
        camera = signals.size();
        add("Camera view", "", 10);
        radio = signals.size();
        add("Radio burst", "dB", 8);
    }

    /** Another telling of what is already watched. */
    private static boolean copy(Sensor s) {
        for (int type : COPIES) if (s.getType() == type) return true;
        String name = s.getName().toLowerCase(java.util.Locale.US);
        return name.contains("uncalibrated") || name.contains("interrupt") || name.contains("light strm")
                || name.contains("cct") || name.contains("auto brightness"); // the light sensor again
    }

    private static final String[] HANDLING = {"grip", "orientation", "touch", "palm", "tilt", "pick up", "pocket",
            "cover", "gesture", "step", "hall ic"};

    /** Sensors that only say how the phone is being held or carried. */
    private static boolean handling(Sensor s) {
        String name = s.getName().toLowerCase(java.util.Locale.US);
        for (String word : HANDLING) if (name.contains(word)) return true;
        return false;
    }

    private void add(String name, String unit, float floor) { signals.add(new Signal(name, unit, floor)); }

    boolean running() { return running; }

    float threshold(int i) {
        Signal g = signals.get(i);
        float floor = g.floor;
        if (i == LIGHT) floor = Math.max(floor, g.mean * 0.2f);
        // among hundreds, a few coming and going is nothing
        if (g.name.equals("Wi-Fi networks") || g.name.equals("Bluetooth devices")) floor = Math.max(floor, g.mean * 0.1f);
        if (i > VOLTAGE && i != camera && i != radio) floor = Math.max(floor, Math.abs(g.mean) * 0.15f);
        return Rules.threshold(floor, Math.max(g.spread, g.normal * 2 / 3), sensitivity);
    }

    /** Sitting still, walking and riding each have their own idea of normal, kept from one day to the next. */
    private SharedPreferences normals() { return context.getSharedPreferences("normal", Context.MODE_PRIVATE); }

    private void saveNormals() {
        SharedPreferences.Editor edit = normals().edit();
        for (Signal g : signals) if (g.normal > 0) edit.putFloat(kind + "|" + g.name, g.normal);
        edit.apply();
    }

    private void loadNormals() {
        SharedPreferences kept = normals();
        for (Signal g : signals) g.normal = kept.getFloat(kind + "|" + g.name, 0);
    }

    private void doing(long t) {
        String now = motion.kind(t);
        if (now.equals(kind)) return;
        saveNormals();
        boolean ride = now.equals(Motion.RIDING), rode = kind.equals(Motion.RIDING);
        kind = now;
        loadNormals();
        for (Signal g : signals) g.rebase(t);
        if (ride) news.accept("Riding now. Tests wait until you stop");
        else if (rode) news.accept("No longer riding");
    }

    private final Air.Bluetooth scan = new Air.Bluetooth() {
        @Override public void heard(ScanResult result) {
            if (!running) return;
            devices.put(result.getDevice().getAddress(), SystemClock.elapsedRealtime());
            if (result.getRssi() != 127) strongest = Math.max(strongest, result.getRssi());
            String name = result.getScanRecord() == null ? null : result.getScanRecord().getDeviceName();
            Watcher.this.heard("Bluetooth", result.getDevice().getAddress(), name, result.getRssi());
            trait(result);
        }

        @Override public void failed(int error) {
            if (running) news.accept("Bluetooth would not listen (error " + error + "). Trying again in a minute");
        }
    };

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
            news.accept((dark ? "Screen off" : "Screen on") + (!Air.scanning() ? "" : dark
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
            int strength = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, (short) -100);
            heard("Bluetooth", d.getAddress(), name, strength);
            Walks.bluetooth(d.getAddress(), strength, name);
        }
    };

    /** Where the phone is, latitude then longitude, if it was found lately and closely enough; else null. */
    @SuppressLint("MissingPermission")
    double[] here() {
        if (!allowed(Manifest.permission.ACCESS_FINE_LOCATION)) return null;
        LocationManager places = context.getSystemService(LocationManager.class);
        Location best = null;
        for (String provider : places.getProviders(true)) {
            Location l = places.getLastKnownLocation(provider);
            if (l == null || !l.hasAccuracy() || l.getAccuracy() > 150) continue;
            if (SystemClock.elapsedRealtimeNanos() - l.getElapsedRealtimeNanos() > 120_000_000_000L) continue;
            if (best == null || l.getAccuracy() < best.getAccuracy()) best = l;
        }
        return best == null ? null : new double[]{best.getLatitude(), best.getLongitude()};
    }

    private void heard(String kind, String address, String name, int strength) {
        heard(kind, address, name, strength, SystemClock.elapsedRealtime());
    }

    /** t is when it was really heard. Android hands the same Wi-Fi answer out again for a while, and that is not hearing it again. */
    private void heard(String kind, String address, String name, int strength, long t) {
        if (!running) return;
        if (strength == 127) strength = -100;
        Device d = found.get(kind + address);
        boolean fresh = d == null;
        if (!fresh && t <= d.lastSeen) return;
        if (fresh) {
            d = new Device(kind, address);
            d.firstSeen = t;
            found.put(kind + address, d);
        }
        if (name != null && !name.isEmpty()) d.name = name;
        d.strength = strength;
        d.best = Math.max(d.best, strength);
        d.times++;
        d.lastSeen = t;
        if (fresh) arrival.accept(d);
    }

    @SuppressLint("MissingPermission")
    void start() {
        if (running) return;
        running = true;
        startedAt = SystemClock.elapsedRealtime();
        for (Signal g : signals) { g.seen = false; g.changedAt = 0; g.off = ""; }
        magnetClose = false;
        magnetSince = 0;
        wifiFrom = wifiSeenAt = startedAt;
        found.clear();
        motion.reset();
        kind = Motion.STILL;
        loadNormals();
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
                if (places.getAllProviders().contains(LocationManager.NETWORK_PROVIDER)) { // for indoors, where GPS is lost
                    places.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 30000, 0, location, Looper.getMainLooper());
                }
            } catch (IllegalArgumentException ignored) { } // no GPS on this phone
        }
        dark = !context.getSystemService(PowerManager.class).isInteractive();
        IntentFilter screens = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        screens.addAction(Intent.ACTION_SCREEN_ON);
        context.registerReceiver(screen, screens);
        countFrom = startedAt;
        Air.join(context, scan);
        if (allowed(Manifest.permission.RECORD_AUDIO)) listen();
        poll.run();
    }

    @SuppressLint("MissingPermission")
    void stop() {
        if (!running) return;
        running = false;
        saveNormals();
        handler.removeCallbacks(poll);
        context.unregisterReceiver(classic);
        context.unregisterReceiver(screen);
        BluetoothAdapter bluetooth = context.getSystemService(BluetoothManager.class).getAdapter();
        if (bluetooth != null && allowed(Manifest.permission.BLUETOOTH_SCAN)) bluetooth.cancelDiscovery();
        context.getSystemService(SensorManager.class).unregisterListener(this);
        Air.leave(scan);
        devices.clear();
        LocationManager places = context.getSystemService(LocationManager.class);
        places.unregisterGnssStatusCallback(satellites);
        places.removeUpdates(location);
        Mic.tap = null;
        if (microphone != null) {
            try { microphone.join(500); } catch (InterruptedException ignored) { }
            microphone = null;
        }
    }

    private boolean allowed(String permission) {
        return Compat.granted(context, permission);
    }

    private static final int RATE = 48000, CHUNK = 4096; // about a tenth of a second; only the loudness is kept
    private final short[] gathered = new short[CHUNK];
    private int filled, ownChirp;
    private final Hush hush = new Hush();

    /** True while this phone's own chirps can be heard by people, and so are part of the sound. */
    boolean chirpsHeard() { return ownChirp > 0 && ownChirp < 17500; }

    private void listen() {
        filled = 0;
        ownChirp = 0;
        // while a walk has the microphone, the sound comes from there
        Mic.tap = (samples, count, above) -> {
            if (!running) return;
            ownChirp = above;
            if (above >= 17500) hush.clean(samples, count);
            gather(samples, count);
        };
        microphone = new Thread(() -> {
            AudioRecord mic = null;
            short[] buf = new short[CHUNK];
            boolean elsewhere = false;
            long tried = 0;
            while (running) {
                if (Mic.taken()) {
                    if (mic != null) { mic.release(); mic = null; }
                    if (!elsewhere) { elsewhere = true; changedEars(); }
                    SystemClock.sleep(50);
                    continue;
                }
                if (elsewhere) { elsewhere = false; ownChirp = 0; changedEars(); }
                if (mic == null) {
                    if (SystemClock.elapsedRealtime() - tried < 1000 || (mic = open()) == null) {
                        if (SystemClock.elapsedRealtime() - tried >= 1000) tried = SystemClock.elapsedRealtime();
                        SystemClock.sleep(100);
                        continue;
                    }
                }
                int n = mic.read(buf, 0, buf.length);
                if (n <= 0) { mic.release(); mic = null; SystemClock.sleep(1000); continue; }
                gather(buf, n);
            }
            if (mic != null) mic.release();
        });
        microphone.start();
    }

    @SuppressLint("MissingPermission") // checked before listening starts
    private AudioRecord open() {
        int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        for (int source : new int[]{MediaRecorder.AudioSource.UNPROCESSED, MediaRecorder.AudioSource.MIC}) { // not every phone offers raw sound
            try {
                AudioRecord record = new AudioRecord(source, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 8192));
                if (record.getState() == AudioRecord.STATE_INITIALIZED) {
                    site.referralmarket.liminalmap.Shared.ownMic(context, record); // never the car's or earbuds' mic
                    record.startRecording();
                    return record;
                }
                record.release();
            } catch (IllegalArgumentException | IllegalStateException ignored) { }
        }
        return null;
    }

    /** The other microphone, or the same one set up differently, reads differently, so start afresh instead of reporting a change. */
    private void changedEars() {
        handler.post(() -> signals.get(SOUND).seen = false);
    }

    private synchronized void gather(short[] samples, int count) {
        for (int from = 0; from < count; ) {
            int n = Math.min(count - from, CHUNK - filled);
            System.arraycopy(samples, from, gathered, filled, n);
            filled += n;
            from += n;
            if (filled < CHUNK) return;
            filled = 0;
            if (clips != null) clips.add(gathered, CHUNK);
            Consumer<float[]> picture = spectrum;
            for (int at = 0; picture != null && at + Fft.SIZE <= CHUNK; at += Fft.SIZE) {
                float[] loudness = Fft.loudness(gathered, at);
                handler.post(() -> picture.accept(loudness));
            }
            double sum = 0;
            for (int i = 0; i < CHUNK; i++) sum += (double) gathered[i] * gathered[i];
            float db = (float) (20 * Math.log10(Math.sqrt(sum / CHUNK) + 1));
            handler.post(() -> feed(SOUND, db));
        }
    }

    private final Runnable poll = new Runnable() {
        @SuppressLint("MissingPermission")
        @Override public void run() {
            long t = SystemClock.elapsedRealtime();
            doing(t);
            BluetoothAdapter bluetooth = context.getSystemService(BluetoothManager.class).getAdapter();
            boolean bluetoothOff = bluetooth != null && !bluetooth.isEnabled();
            if (bluetoothOff) {
                off(BLUETOOTH, "Bluetooth is off");
                off(BT_STRENGTH, "Bluetooth is off");
                devices.clear();
                strongest = -200;
                countFrom = t;
            } else {
                on(BLUETOOTH);
                on(BT_STRENGTH);
            }
            if (Air.scanning() && !bluetoothOff) {
                // as long as the gap between the app's own searches, which crowd out listening while they run,
                // so that every count takes in exactly one search and they cannot make it rise and fall
                int lately = SEARCH_MS;
                devices.values().removeIf(when -> t - when > lately);
                if (t - countFrom > lately) feed(BLUETOOTH, devices.size());
                if (strongest > -200) { feed(BT_STRENGTH, strongest); strongest = -200; }
            }
            if (bluetooth != null && bluetooth.isEnabled() && allowed(Manifest.permission.BLUETOOTH_SCAN)
                    && t - lastDiscovery >= SEARCH_MS) {
                bluetooth.startDiscovery();
                lastDiscovery = t;
            }
            wifi(t);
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

    /** Only what was really heard lately counts: Android goes on handing out old answers after Wi-Fi goes off. */
    @SuppressLint("MissingPermission")
    private void wifi(long t) {
        String why = "";
        WifiManager wifi = context.getApplicationContext().getSystemService(WifiManager.class);
        LocationManager places = context.getSystemService(LocationManager.class);
        if (!allowed(Manifest.permission.ACCESS_FINE_LOCATION)) why = "Wi-Fi needs precise location allowed";
        else if (wifi == null) why = "This phone has no Wi-Fi";
        else if (Build.VERSION.SDK_INT >= 28 && places != null && !places.isLocationEnabled()) why = "Location is off, so no Wi-Fi";
        else if (!wifi.isWifiEnabled() && !wifi.isScanAlwaysAvailable()) why = "Wi-Fi is off";
        int best = -200;
        if (why.isEmpty()) {
            Air.wifi(context);
            if (t - startedAt < 3000) return;
            long micros = SystemClock.elapsedRealtime() * 1000;
            for (android.net.wifi.ScanResult r : wifi.getScanResults()) {
                if (micros - r.timestamp > WIFI_OLD_MS * 1000) continue;
                best = Math.max(best, r.level);
                heard("Wi-Fi", r.BSSID, r.SSID, r.level, r.timestamp / 1000);
                Device d = found.get("Wi-Fi" + r.BSSID);
                if (d != null) d.mhz = r.frequency;
            }
            if (best > -200) wifiSeenAt = t;
            else if (t - wifiSeenAt > WIFI_OLD_MS) why = "No Wi-Fi heard lately";
        }
        if (!why.isEmpty()) {
            off(WIFI, why);
            off(WIFI_STRENGTH, why);
            wifiFrom = t; // the count needs a while to fill up again before it means anything
            return;
        }
        on(WIFI);
        on(WIFI_STRENGTH);
        int networks = 0;
        for (Device d : found.values()) if (d.kind.equals("Wi-Fi") && t - d.lastSeen < WIFI_OLD_MS) networks++;
        if (t - wifiFrom > 40000) feed(WIFI, networks);
        if (best > -200) feed(WIFI_STRENGTH, best);
    }

    private void off(int i, String why) {
        Signal g = signals.get(i);
        if (why.equals(g.off)) return;
        g.off = why;
        g.seen = false; // so that coming back is not counted as a change
        news.accept(why);
    }

    private void on(int i) { signals.get(i).off = ""; }

    boolean magnetClose() { return magnetClose; }

    /** A magnet swamps the earth's field, so the compass and the magnetic readings stop meaning anything. */
    private void magnet(float strength) {
        long t = SystemClock.elapsedRealtime();
        if (strength < (magnetClose ? MAGNET - 15 : MAGNET)) {
            magnetClose = false;
            magnetSince = 0;
        } else if (magnetSince == 0) {
            magnetSince = t;
        } else if (!magnetClose && t - magnetSince > 3000) {
            magnetClose = true;
            news.accept("A magnet is close (" + Math.round(strength) + " µT), so magnetic readings are off");
        }
    }

    /** A reading from the camera or the radio receiver. */
    void external(int i, float x) { feed(i, x); }

    private void feed(int i, float x) {
        if (!running || Float.isNaN(x) || Float.isInfinite(x)) return;
        Signal g = signals.get(i);
        if (i == TURN && x > TURNING) {
            turnedAt = SystemClock.elapsedRealtime();
            motion.turned(turnedAt);
        }
        if (g.step(x, SystemClock.elapsedRealtime(), threshold(i), i == camera || i == radio)) {
            listener.changed(i, g.before, x);
        }
    }

    @Override public void onSensorChanged(SensorEvent e) {
        Integer i = sensorIndex.get(e.sensor);
        if (i == null || e.values.length == 0) return;
        float[] v = e.values;
        float length = v.length >= 3 ? (float) Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) : v[0];
        if (running && i == MOVE) motion.pull(SystemClock.elapsedRealtime(), length, buzzing.getAsBoolean());
        if (running && i == MAGNETIC) magnet(length);
        if (running && i == PROXIMITY) motion.cover(SystemClock.elapsedRealtime(), v[0] < Math.min(5, e.sensor.getMaximumRange()));
        feed(i, length);
    }

    @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
}
