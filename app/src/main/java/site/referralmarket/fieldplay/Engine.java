package site.referralmarket.fieldplay;

import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.wifi.WifiManager;
import android.nfc.NfcAdapter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Drives every output from a Config and remembers what ran when. */
final class Engine {
    interface Screen { void flash(boolean on, int color, int strength); }

    private static final int RADIO_MIN_MS = 200;
    private static final int FLASH_MIN_PERIOD_MS = 334; // at most 3 flashes a second
    private static final int HOTSPOT_MIN_MS = 3000;

    private static final class Entry {
        final long time; final Config config;
        Entry(long time, Config config) { this.time = time; this.config = config; }
    }

    private final Activity activity;
    private final Screen screen;
    private final Consumer<String> problem;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Tone speaker = new Tone(), coil = new Tone();
    private final AudioManager audio;
    private final Vibrator vibrator;
    final NfcAdapter nfc;
    boolean cameraBusy;
    Consumer<Config> changed = c -> { };
    private final CameraManager cameras;
    private final WifiManager wifi;
    private final List<Entry> history = new ArrayList<>();
    private Config now = new Config();
    private BluetoothLeAdvertiser advertiser;
    private WifiManager.LocalOnlyHotspotReservation hotspot;
    private boolean phaseOn, hotspotOn, hotspotWanted, hotspotPending;
    private boolean hotspotSaid; // that it could not start
    private boolean hotspotLive; // one has started since these settings were put on
    Consumer<String> started = name -> { }; // a hotspot came up, under this name
    private int hotspotRun;
    private long nextAt, anchor;

    private final AdvertiseCallback advertiseCallback = new AdvertiseCallback() {
        @Override public void onStartFailure(int errorCode) {
            problem.accept("Bluetooth could not transmit (error " + errorCode + ")");
        }
    };

    Engine(Activity activity, Screen screen, Consumer<String> problem) {
        this.activity = activity;
        this.screen = screen;
        this.problem = problem;
        audio = activity.getSystemService(AudioManager.class);
        vibrator = Compat.vibrator(activity);
        nfc = NfcAdapter.getDefaultAdapter(activity);
        cameras = activity.getSystemService(CameraManager.class);
        wifi = activity.getApplicationContext().getSystemService(WifiManager.class);
    }

    boolean hasVibrator() { return vibrator.hasVibrator(); }

    Config current() { return now.copy(); }

    AudioDeviceInfo find(int... types) {
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            for (int type : types) if (d.getType() == type) return d;
        }
        return null;
    }

    AudioDeviceInfo plugged() {
        return find(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE);
    }

    /** Everything that was running at any moment in the last few seconds, merged. */
    Config recent(long ms) {
        long now = SystemClock.elapsedRealtime(), from = now - ms;
        Config merged = null;
        long endedAt = now;
        for (int i = history.size() - 1; i >= 0 && endedAt >= from; i--) {
            Entry e = history.get(i);
            if (e.config.mask != 0) {
                if (merged == null) merged = e.config.copy(); // newest settings win
                else merged.mask |= e.config.mask;
            }
            endedAt = e.time;
        }
        return merged == null ? new Config() : merged;
    }

    void apply(Config wanted) {
        halt();
        now = wanted.copy();
        remember();
        if (now.mask == 0) return;
        if (now.has(Config.BLUETOOTH)) {
            BluetoothAdapter adapter = activity.getSystemService(BluetoothManager.class).getAdapter();
            advertiser = adapter != null && adapter.isEnabled() ? adapter.getBluetoothLeAdvertiser() : null;
        }
        int on = onTime(), off = offTime();
        double level = now.strength / 100.0;
        if (now.has(Config.SPEAKER)) {
            speaker.start(find(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER), on, off, now.hz, now.hz, level, 0);
        }
        if (now.has(Config.COIL) && plugged() != null) {
            coil.start(plugged(), on, off, now.hz, now.rightHz, level, now.stereo);
        }
        if (now.has(Config.HOTSPOT)) { hotspotWanted = true; hotspotTick.run(); }
        phaseOn = false;
        nextAt = anchor = SystemClock.uptimeMillis();
        tick.run();
    }

    /** One on and off of what is running, in ms; 0 when nothing is. */
    long period() {
        if (now.mask == 0) return 0;
        if (now.mask == 1 << Config.HOTSPOT)
            return hotspotLive ? Math.max(now.onMs, HOTSPOT_MIN_MS) + Math.max(now.offMs, HOTSPOT_MIN_MS) : 0;
        return onTime() + offTime();
    }

    /** How long the current beat has been going. */
    long since() { return SystemClock.uptimeMillis() - anchor; }

    void stop() {
        halt();
        now.mask = 0;
        remember();
    }

    /** What is really going out: a hotspot asked for is not one until the phone has made it. */
    private Config real() {
        Config c = now.copy();
        if (c.has(Config.HOTSPOT) && !hotspotLive) c.mask &= ~(1 << Config.HOTSPOT);
        return c;
    }

    private void remember() {
        Config real = real();
        history.add(new Entry(SystemClock.elapsedRealtime(), real));
        if (history.size() > 200) history.remove(0);
        changed.accept(real);
    }

    /** The last try at a hotspot failed. */
    boolean hotspotFailed() { return hotspotSaid; }

    private boolean flashing() { return now.has(Config.TORCH) || now.has(Config.SCREEN); }

    private boolean radio() { return now.has(Config.NFC) || now.has(Config.BLUETOOTH); }

    private int onTime() {
        int on = radio() ? Math.max(now.onMs, RADIO_MIN_MS) : now.onMs;
        return flashing() ? Math.max(on, FLASH_MIN_PERIOD_MS / 2) : on;
    }

    private int offTime() {
        int off = radio() ? Math.max(now.offMs, RADIO_MIN_MS) : now.offMs;
        return flashing() ? Math.max(off, FLASH_MIN_PERIOD_MS / 2) : off;
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            phaseOn = !phaseOn;
            int length = phaseOn ? onTime() : offTime();
            try {
                if (now.has(Config.VIBRATE) && phaseOn) {
                    vibrator.vibrate(VibrationEffect.createOneShot(length, Math.max(1, now.strength * 255 / 100)));
                }
                if (now.has(Config.NFC)) nfcField(phaseOn);
                if (now.has(Config.BLUETOOTH)) bluetooth(phaseOn);
                if (now.has(Config.TORCH) && !cameraBusy) torch(phaseOn);
                if (now.has(Config.SCREEN)) screen.flash(phaseOn, now.color, now.strength);
            } catch (Exception e) {
                problem.accept("An output failed: " + e.getMessage());
            }
            nextAt += length;
            handler.postAtTime(this, nextAt);
        }
    };

    private void halt() {
        hotspotLive = false;
        handler.removeCallbacks(tick);
        handler.removeCallbacks(hotspotTick);
        speaker.stop();
        coil.stop();
        vibrator.cancel();
        try {
            if (now.has(Config.NFC) && nfc != null) {
                if (Build.VERSION.SDK_INT >= 35) nfc.resetDiscoveryTechnology(activity);
                else nfc.disableReaderMode(activity);
            }
            if (now.has(Config.BLUETOOTH)) bluetooth(false);
            if (now.has(Config.TORCH) && !cameraBusy) torch(false);
        } catch (Exception e) {
            problem.accept("Could not switch an output off: " + e.getMessage());
        }
        screen.flash(false, 0, -1);
        hotspotWanted = false;
        closeHotspot();
    }

    private void nfcField(boolean on) {
        if (Build.VERSION.SDK_INT >= 35) {
            int poll = on ? NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B
                    | NfcAdapter.FLAG_READER_NFC_F | NfcAdapter.FLAG_READER_NFC_V
                    : NfcAdapter.FLAG_READER_DISABLE;
            nfc.setDiscoveryTechnology(activity, poll, NfcAdapter.FLAG_LISTEN_DISABLE);
        } else if (on) {
            nfc.enableReaderMode(activity, tag -> { }, NfcAdapter.FLAG_READER_NFC_A, null);
        } else {
            nfc.disableReaderMode(activity);
        }
    }

    private void bluetooth(boolean on) {
        if (advertiser == null) return;
        try {
            advertiser.stopAdvertising(advertiseCallback);
            if (on) {
                advertiser.startAdvertising(
                        new AdvertiseSettings.Builder()
                                .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                                .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
                                .setConnectable(false).build(),
                        new AdvertiseData.Builder()
                                .addManufacturerData(0xFFFF, new byte[]{'F', 'P'}).build(),
                        advertiseCallback);
            }
        } catch (IllegalStateException | SecurityException e) {
            problem.accept("Bluetooth stopped");
        }
    }

    private void torch(boolean on) throws Exception {
        for (String id : cameras.getCameraIdList()) {
            CameraCharacteristics info = cameras.getCameraCharacteristics(id);
            if (!Boolean.TRUE.equals(info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE))) continue;
            Integer max = Build.VERSION.SDK_INT >= 33
                    ? info.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) : null;
            if (on && Build.VERSION.SDK_INT >= 33 && max != null && max > 1) {
                cameras.turnOnTorchWithStrengthLevel(id, Math.max(1, now.strength * max / 100));
            } else {
                cameras.setTorchMode(id, on);
            }
            return;
        }
    }

    private final Runnable hotspotTick = new Runnable() {
        @Override public void run() {
            if (!hotspotWanted) return;
            hotspotOn = !hotspotOn;
            if (hotspotOn) openHotspot(); else closeHotspot(); // a late start is closed on arrival
            handler.postDelayed(this, Math.max(hotspotOn ? now.onMs : now.offMs, HOTSPOT_MIN_MS));
        }
    };

    private void openHotspot() {
        final int run = ++hotspotRun;
        if (hotspotPending || hotspot != null) return; // still waiting on the last one
        hotspotPending = true;
        try {
            wifi.startLocalOnlyHotspot(new WifiManager.LocalOnlyHotspotCallback() {
                @Override public void onStarted(WifiManager.LocalOnlyHotspotReservation reservation) {
                    hotspotPending = hotspotSaid = false;
                    if (!hotspotWanted || !hotspotOn) { reservation.close(); return; }
                    hotspot = reservation;
                    String name = name(reservation);
                    started.accept(name);
                    if (!hotspotLive) { hotspotLive = true; remember(); }
                }
                @Override public void onFailed(int reason) {
                    hotspotPending = false;
                    if (hotspotLive) { hotspotLive = false; remember(); }
                    if (hotspotSaid) return; // once is enough until it has worked again
                    hotspotSaid = true;
                    problem.accept(reason == ERROR_INCOMPATIBLE_MODE ? "Hotspot could not start. Turn off the phone's own hotspot and try again"
                            : "Hotspot could not start (error " + reason + ")");
                }
            }, handler);
        } catch (IllegalStateException | SecurityException e) {
            hotspotPending = false;
            problem.accept("Hotspot could not start: " + e.getMessage());
        }
    }

    @SuppressWarnings("deprecation")
    private static String name(WifiManager.LocalOnlyHotspotReservation reservation) {
        String name = null;
        if (Build.VERSION.SDK_INT >= 33) {
            android.net.wifi.WifiSsid ssid = reservation.getSoftApConfiguration().getWifiSsid();
            if (ssid != null) name = ssid.toString();
        } else if (Build.VERSION.SDK_INT >= 30) {
            name = reservation.getSoftApConfiguration().getSsid();
        } else if (reservation.getWifiConfiguration() != null) {
            name = reservation.getWifiConfiguration().SSID;
        }
        return name == null ? "" : name.replace("\"", "");
    }

    private void closeHotspot() {
        hotspotRun++;
        if (hotspot != null) { hotspot.close(); hotspot = null; }
        if (!hotspotWanted) hotspotOn = false;
    }
}
