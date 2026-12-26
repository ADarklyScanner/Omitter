package site.referralmarket.liminalmap;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothServerSocket;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * The linked phones' swap of recordings and maps, over a Bluetooth connection that only works once Android has
 * paired the two, which it asks about on both screens. The phone that stays listens; the walking one calls.
 */
@SuppressLint({"MissingPermission", "NewApi"}) // the link already has the permission, and able() checks the version
final class Exchange {
    private final Context context;
    private BluetoothServerSocket server;
    private volatile BluetoothSocket socket;
    private volatile boolean busy, closed;
    private volatile String said = "";

    Exchange(Context context) { this.context = context.getApplicationContext(); }

    static boolean able() { return Build.VERSION.SDK_INT >= 29; }

    private static SharedPreferences settings(Context c) { return c.getSharedPreferences("swap", Context.MODE_PRIVATE); }

    static boolean on(Context c) { return able() && settings(c).getBoolean("on", true); }

    static void set(Context c, boolean on) { settings(c).edit().putBoolean("on", on).apply(); }

    /** What it is doing or last did, for the screen. */
    String say() { return said; }

    /** The phone that stays: the number to call it on, or 0 if it can't be called. */
    synchronized int listen() {
        if (!able()) return 0;
        if (server != null) return server.getPsm();
        try {
            BluetoothAdapter adapter = context.getSystemService(BluetoothManager.class).getAdapter();
            server = adapter.listenUsingL2capChannel();
        } catch (IOException | RuntimeException e) {
            said = "Couldn't get ready to swap recordings";
            return 0;
        }
        BluetoothServerSocket listening = server;
        new Thread(() -> {
            while (!closed) {
                try (BluetoothSocket call = listening.accept()) {
                    if (on(context)) swap(call);
                } catch (IOException | RuntimeException e) {
                    if (closed) return;
                    said = "The swap was cut off. It carries on next time they link";
                    try { Thread.sleep(2000); } catch (InterruptedException stop) { return; }
                }
            }
        }).start();
        return server.getPsm();
    }

    /** The walking phone. */
    void call(BluetoothDevice device, int psm) {
        if (!able() || busy || closed || device == null || psm <= 0 || !on(context)) return;
        busy = true;
        new Thread(() -> {
            try (BluetoothSocket call = device.createL2capChannel(psm)) {
                socket = call;
                call.connect();
                swap(call);
            } catch (IOException | RuntimeException e) {
                if (!closed) said = "Couldn't swap recordings. If Android asks to pair the two phones, allow it on both";
            } finally {
                socket = null;
                busy = false;
            }
        }).start();
    }

    private void swap(BluetoothSocket call) throws IOException {
        SharedPreferences theirs = context.getSharedPreferences("theirs", Context.MODE_PRIVATE);
        Map<String, Long> had = new HashMap<>();
        for (Map.Entry<String, ?> e : theirs.getAll().entrySet()) {
            try { had.put(e.getKey(), Long.parseLong(String.valueOf(e.getValue()))); } catch (NumberFormatException ignored) { }
        }
        SharedPreferences kept = context.getSharedPreferences("names", Context.MODE_PRIVATE);
        Map<String, String> names = new HashMap<>(), called = new HashMap<>();
        for (Map.Entry<String, ?> e : kept.getAll().entrySet()) names.put("maps/" + e.getKey(), String.valueOf(e.getValue()));
        said = "Swapping recordings";
        try {
            Parcel.Done done = Parcel.swap(context.getFilesDir(), call.getInputStream(), call.getOutputStream(), had, names, called,
                    (n, of) -> said = "Sending " + n + " of " + of + " to the other phone");
            said = done.recordings + done.maps == 0 ? done.sent == 0 ? "Both phones have everything" : "Sent what was new to the other phone"
                    : "Got " + count(done.recordings, "recording") + " and " + count(done.maps, "map") + " from the other phone";
        } finally { // whatever did arrive is remembered, so it isn't fetched again
            SharedPreferences.Editor edit = theirs.edit();
            synchronized (had) { for (Map.Entry<String, Long> e : had.entrySet()) edit.putString(e.getKey(), String.valueOf(e.getValue())); }
            edit.apply();
            SharedPreferences.Editor name = kept.edit();
            for (Map.Entry<String, String> e : called.entrySet()) {
                String theirName = e.getValue().isEmpty() ? "Map" : e.getValue();
                name.putString(e.getKey(), theirName.startsWith(FROM) ? theirName : FROM + theirName);
            }
            name.apply();
        }
    }

    static final String FROM = "Other phone: ";

    private static String count(int n, String one) { return n + " " + one + (n == 1 ? "" : "s"); }

    synchronized void close() {
        closed = true;
        try {
            if (server != null) server.close();
            BluetoothSocket s = socket;
            if (s != null) s.close();
        } catch (IOException ignored) { }
        server = null;
    }
}
