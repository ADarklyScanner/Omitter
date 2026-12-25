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
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.PowerManager;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * One Bluetooth search and one Wi-Fi scan for the whole app, however many parts of it are listening.
 * Android only allows so many of each, so two of everything would hear less, not more.
 */
public final class Air {
    public interface Bluetooth {
        void heard(ScanResult result);
        default void failed(int error) { }
    }

    private static final int AGAIN_MS = 5 * 60000; // Android quietly stops listening for a scan left on for long
    private static final List<Bluetooth> listening = new CopyOnWriteArrayList<>();
    private static final Handler handler = new Handler(Looper.getMainLooper());
    private static Context context;
    private static BluetoothLeScanner scanner;
    private static boolean dark; // the screen is off
    private static long startedAt, wifiAt;
    private static boolean wifiRefused;

    private Air() { }

    /** Starts hearing Bluetooth, if nothing was already. Safe to call again. */
    public static synchronized void join(Context from, Bluetooth who) {
        if (listening.contains(who)) return;
        boolean first = listening.isEmpty();
        listening.add(who);
        if (!first) { if (scanner == null) start(); return; }
        context = from.getApplicationContext();
        dark = !context.getSystemService(PowerManager.class).isInteractive();
        IntentFilter screens = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        screens.addAction(Intent.ACTION_SCREEN_ON);
        context.registerReceiver(screen, screens);
        start();
    }

    public static synchronized void leave(Bluetooth who) {
        if (!listening.remove(who) || !listening.isEmpty()) return;
        handler.removeCallbacks(again);
        context.unregisterReceiver(screen);
        stop();
    }

    /** True while Bluetooth is really being heard. */
    public static synchronized boolean scanning() { return scanner != null; }

    private static void stop() {
        try { if (scanner != null) scanner.stopScan(found); } catch (IllegalStateException | SecurityException ignored) { }
        scanner = null;
    }

    @SuppressLint("MissingPermission")
    private static synchronized void start() {
        handler.removeCallbacks(again);
        if (listening.isEmpty()) return;
        handler.postDelayed(again, AGAIN_MS);
        stop();
        if (!Phone.granted(context, Manifest.permission.BLUETOOTH_SCAN)) return;
        try {
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            scanner = adapter != null && adapter.isEnabled() ? adapter.getBluetoothLeScanner() : null;
            if (scanner == null) return;
            startedAt = SystemClock.elapsedRealtime();
            scanner.startScan(dark ? commonKinds() : null,
                    new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), found);
        } catch (IllegalStateException | SecurityException e) {
            scanner = null; // switched off just now
        }
    }

    private static final Runnable again = Air::start;

    private static final BroadcastReceiver screen = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent intent) {
            boolean off = Intent.ACTION_SCREEN_OFF.equals(intent.getAction());
            synchronized (Air.class) {
                if (off == dark) return;
                dark = off;
                handler.removeCallbacks(again);
                handler.postDelayed(again, Math.max(500, startedAt + 7000 - SystemClock.elapsedRealtime())); // Android allows 5 starts in 30 s
            }
        }
    };

    private static final ScanCallback found = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult result) {
            for (Bluetooth to : listening) to.heard(result);
        }

        @Override public void onScanFailed(int error) {
            if (error == SCAN_FAILED_ALREADY_STARTED) return;
            synchronized (Air.class) {
                scanner = null;
                handler.removeCallbacks(again);
                handler.postDelayed(again, 60000);
            }
            for (Bluetooth to : listening) to.failed(error);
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

    /** Asks for a Wi-Fi scan if it is time for one. Null when it is not, false when Android refused. */
    @SuppressWarnings("deprecation")
    public static synchronized Boolean wifi(Context from) {
        WifiManager wifi = from.getApplicationContext().getSystemService(WifiManager.class);
        if (wifi == null || !Phone.granted(from, Manifest.permission.ACCESS_FINE_LOCATION)) return null;
        // Android limits this unless "Wi-Fi scan throttling" is off in Developer options
        long t = SystemClock.elapsedRealtime(), gap = Build.VERSION.SDK_INT >= 30 && !wifi.isScanThrottleEnabled() ? 4000 : 31000;
        if (wifiAt != 0 && t - wifiAt <= gap) return null;
        wifiAt = t;
        wifiRefused = !wifi.startScan();
        return !wifiRefused;
    }

    static synchronized boolean wifiRefused() { return wifiRefused; }
}
