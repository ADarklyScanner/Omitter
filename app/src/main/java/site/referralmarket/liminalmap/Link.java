package site.referralmarket.liminalmap;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattServer;
import android.bluetooth.BluetoothGattServerCallback;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;

import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.UUID;

/**
 * Short lines of text between two phones over Bluetooth, with no pairing and nothing over the internet. The phone
 * that stays put announces itself; the walking one finds it. Everything here happens on the screen's thread.
 *
 * Bluetooth can go on saying two phones are connected after the app on one of them has gone, so each says "h" every
 * few seconds and "bye" when it closes, and the other goes back to looking when it hears no more.
 */
@SuppressLint("MissingPermission") // asked for before a link is made
final class Link {
    interface Listener {
        void line(String line);
        void connected(boolean is);
        /** Something only the person can fix. */
        void trouble(String what);
    }

    private static final UUID SERVICE = UUID.fromString("8f1d0c52-5d6b-4f7e-9a34-0c7a1b2e6d10"),
            OUT = UUID.fromString("8f1d0c52-5d6b-4f7e-9a34-0c7a1b2e6d11"), // from the one that stays
            IN = UUID.fromString("8f1d0c52-5d6b-4f7e-9a34-0c7a1b2e6d12"),
            TELL_ME = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private final Context context;
    private final boolean stays;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> waiting = new ArrayDeque<>();
    private boolean open, busy, connected, beats; // beats: the other one says "h", so its silence means something
    private long heard;
    private static final long BEAT = 3000, SILENT = 10000;

    private BluetoothGattServer server;
    private BluetoothLeAdvertiser advertiser;
    private BluetoothDevice other;
    private BluetoothGattCharacteristic out;

    private BluetoothLeScanner scanner;
    private BluetoothGatt gatt;
    private BluetoothGattCharacteristic in;

    Link(Context context, boolean stays, Listener listener) {
        this.context = context.getApplicationContext();
        this.stays = stays;
        this.listener = listener;
    }

    void start() {
        open = true;
        try {
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
            if (adapter == null || !adapter.isEnabled()) { listener.trouble("Bluetooth is off"); return; }
            if (stays) announce(manager, adapter);
            else search(adapter);
        } catch (SecurityException e) {
            listener.trouble("Nearby devices isn't allowed");
        }
    }

    void close() {
        boolean tell = connected && open;
        open = false;
        waiting.clear();
        handler.removeCallbacksAndMessages(null);
        if (tell) { busy = false; waiting.add("bye"); next(); } // and a moment for it to get there
        connected = false;
        if (tell) handler.postDelayed(this::shut, 300);
        else shut();
    }

    private void shut() {
        handler.removeCallbacks(unstick);
        waiting.clear();
        try {
            if (advertiser != null) advertiser.stopAdvertising(announced);
            if (server != null) server.close();
            if (scanner != null) scanner.stopScan(found);
            if (gatt != null) gatt.close();
        } catch (IllegalStateException | SecurityException ignored) { } // Bluetooth went off under us
        advertiser = null;
        server = null;
        scanner = null;
        gatt = null;
        other = null;
        in = null;
    }

    /** The other phone, while connected. */
    BluetoothDevice peer() {
        if (!connected) return null;
        return stays ? other : gatt == null ? null : gatt.getDevice();
    }

    /** Under 20 characters, so it fits in one packet on any phone. Old news is dropped rather than queued up. */
    void send(String line) {
        handler.post(() -> {
            if (!open || !connected) return;
            if (waiting.size() > 6) waiting.poll();
            waiting.add(line);
            next();
        });
    }

    @SuppressWarnings("deprecation")
    private void next() {
        if (busy || !connected || waiting.isEmpty()) return;
        byte[] bytes = waiting.poll().getBytes(StandardCharsets.UTF_8);
        try {
            if (stays) {
                if (server == null || other == null) return;
                out.setValue(bytes);
                busy = server.notifyCharacteristicChanged(other, out, false);
            } else {
                if (gatt == null || in == null) return;
                in.setValue(bytes);
                busy = gatt.writeCharacteristic(in);
            }
        } catch (SecurityException | IllegalArgumentException e) {
            busy = false;
        }
        if (busy) handler.postDelayed(unstick, 2000);
    }

    private final Runnable unstick = () -> { busy = false; next(); };

    private void sent() {
        handler.removeCallbacks(unstick);
        busy = false;
        next();
    }

    private void is(boolean now) {
        if (connected == now) return;
        connected = now;
        busy = false;
        if (!now) waiting.clear();
        handler.removeCallbacks(beat);
        beats = false;
        if (now) {
            heard = SystemClock.elapsedRealtime();
            handler.postDelayed(beat, BEAT);
        }
        listener.connected(now);
    }

    private final Runnable beat = new Runnable() {
        @Override public void run() {
            if (!open || !connected) return;
            if (beats && SystemClock.elapsedRealtime() - heard > SILENT) { lost(); return; }
            send("h");
            handler.postDelayed(this, BEAT);
        }
    };

    private void got(String line) {
        heard = SystemClock.elapsedRealtime();
        if (line.equals("h")) beats = true;
        else if (line.equals("bye")) lost();
        else listener.line(line);
    }

    /** The other app has gone, whatever Bluetooth says. */
    private void lost() {
        if (!stays) { again(); return; }
        try { if (server != null && other != null) server.cancelConnection(other); } catch (SecurityException ignored) { }
        other = null;
        is(false);
        advertise();
    }

    // the phone that stays

    private void announce(BluetoothManager manager, BluetoothAdapter adapter) {
        advertiser = adapter.getBluetoothLeAdvertiser();
        server = manager.openGattServer(context, serving);
        if (advertiser == null || server == null) { listener.trouble("This phone can't be the one that stays. Try the other way round"); return; }
        BluetoothGattService service = new BluetoothGattService(SERVICE, BluetoothGattService.SERVICE_TYPE_PRIMARY);
        out = new BluetoothGattCharacteristic(OUT, BluetoothGattCharacteristic.PROPERTY_NOTIFY, BluetoothGattCharacteristic.PERMISSION_READ);
        out.addDescriptor(new BluetoothGattDescriptor(TELL_ME, BluetoothGattDescriptor.PERMISSION_READ | BluetoothGattDescriptor.PERMISSION_WRITE));
        service.addCharacteristic(out);
        service.addCharacteristic(new BluetoothGattCharacteristic(IN, BluetoothGattCharacteristic.PROPERTY_WRITE, BluetoothGattCharacteristic.PERMISSION_WRITE));
        server.addService(service);
        advertise();
    }

    /** Android may stop announcing once something connects, so it starts over whenever a connection ends. */
    private void advertise() {
        if (advertiser == null) return;
        try {
            advertiser.stopAdvertising(announced);
            advertiser.startAdvertising(new AdvertiseSettings.Builder().setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
                        .setConnectable(true).build(),
                    new AdvertiseData.Builder().addServiceUuid(new ParcelUuid(SERVICE)).setIncludeDeviceName(false).build(), announced);
        } catch (IllegalStateException | SecurityException e) {
            listener.trouble("Couldn't announce itself. Turn Bluetooth off and on");
        }
    }

    private final AdvertiseCallback announced = new AdvertiseCallback() {
        @Override public void onStartFailure(int code) {
            handler.post(() -> { if (open && code != ADVERTISE_FAILED_ALREADY_STARTED) listener.trouble("Couldn't announce itself. Turn Bluetooth off and on"); });
        }
    };

    private final BluetoothGattServerCallback serving = new BluetoothGattServerCallback() {
        @Override public void onConnectionStateChange(BluetoothDevice device, int status, int state) {
            handler.post(() -> {
                if (!open || state != BluetoothProfile.STATE_DISCONNECTED) return;
                if (device.equals(other)) { other = null; is(false); }
                if (other == null) advertise(); // or the walking phone could never find it again
            });
        }

        @Override public void onDescriptorWriteRequest(BluetoothDevice device, int id, BluetoothGattDescriptor d, boolean prepared, boolean answer, int offset, byte[] value) {
            handler.post(() -> {
                if (!open || server == null) return;
                if (answer) server.sendResponse(device, id, BluetoothGatt.GATT_SUCCESS, 0, null);
                if (TELL_ME.equals(d.getUuid())) { other = device; is(true); }
            });
        }

        @Override public void onCharacteristicWriteRequest(BluetoothDevice device, int id, BluetoothGattCharacteristic c, boolean prepared, boolean answer, int offset, byte[] value) {
            String line = value == null ? "" : new String(value, StandardCharsets.UTF_8);
            handler.post(() -> {
                if (!open || server == null) return;
                if (answer) server.sendResponse(device, id, BluetoothGatt.GATT_SUCCESS, 0, null);
                if (IN.equals(c.getUuid()) && device.equals(other)) got(line);
            });
        }

        @Override public void onNotificationSent(BluetoothDevice device, int status) { handler.post(Link.this::sent); }
    };

    // the walking phone

    private void search(BluetoothAdapter adapter) {
        scanner = adapter.getBluetoothLeScanner();
        if (scanner == null) { listener.trouble("Bluetooth is off"); return; }
        scanner.startScan(Collections.singletonList(new ScanFilter.Builder().setServiceUuid(new ParcelUuid(SERVICE)).build()),
                new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), found);
    }

    private final ScanCallback found = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) {
            handler.post(() -> {
                if (!open || gatt != null || scanner == null) return;
                try {
                    scanner.stopScan(found);
                    gatt = r.getDevice().connectGatt(context, false, talking, BluetoothDevice.TRANSPORT_LE);
                } catch (IllegalStateException | SecurityException e) { gatt = null; }
                handler.postDelayed(giveUp, 12000);
            });
        }
    };

    private final Runnable giveUp = () -> { if (!connected) again(); };

    /** Lost it, or never quite got it: look again. */
    private void again() {
        handler.removeCallbacks(giveUp);
        is(false);
        try { if (gatt != null) gatt.close(); } catch (SecurityException ignored) { }
        gatt = null;
        in = null;
        handler.postDelayed(() -> {
            if (!open || gatt != null) return;
            try {
                BluetoothManager manager = context.getSystemService(BluetoothManager.class);
                if (manager.getAdapter().isEnabled()) search(manager.getAdapter());
                else again();
            } catch (IllegalStateException | SecurityException e) { again(); }
        }, 2000);
    }

    private final BluetoothGattCallback talking = new BluetoothGattCallback() {
        @Override public void onConnectionStateChange(BluetoothGatt g, int status, int state) {
            handler.post(() -> {
                if (!open || g != gatt) return;
                if (state == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) g.discoverServices();
                else again();
            });
        }

        @SuppressWarnings("deprecation")
        @Override public void onServicesDiscovered(BluetoothGatt g, int status) {
            handler.post(() -> {
                if (!open || g != gatt) return;
                BluetoothGattService service = g.getService(SERVICE);
                BluetoothGattCharacteristic from = service == null ? null : service.getCharacteristic(OUT);
                BluetoothGattDescriptor tell = from == null ? null : from.getDescriptor(TELL_ME);
                if (tell == null) { again(); return; }
                in = service.getCharacteristic(IN);
                g.setCharacteristicNotification(from, true);
                tell.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
                g.writeDescriptor(tell);
            });
        }

        @Override public void onDescriptorWrite(BluetoothGatt g, BluetoothGattDescriptor d, int status) {
            handler.post(() -> { if (open && g == gatt) { if (status == BluetoothGatt.GATT_SUCCESS) is(true); else again(); } });
        }

        @SuppressWarnings("deprecation")
        @Override public void onCharacteristicChanged(BluetoothGatt g, BluetoothGattCharacteristic c) {
            byte[] value = c.getValue();
            String line = value == null ? "" : new String(value, StandardCharsets.UTF_8);
            handler.post(() -> { if (open && g == gatt && connected) got(line); });
        }

        @Override public void onCharacteristicWrite(BluetoothGatt g, BluetoothGattCharacteristic c, int status) { handler.post(Link.this::sent); }
    };
}
