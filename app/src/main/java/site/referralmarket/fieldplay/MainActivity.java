package site.referralmarket.fieldplay;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.AdvertiseCallback;
import android.bluetooth.le.AdvertiseData;
import android.bluetooth.le.AdvertiseSettings;
import android.bluetooth.le.BluetoothLeAdvertiser;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.nfc.NfcAdapter;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;
import android.provider.Settings;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.function.IntConsumer;

public class MainActivity extends Activity {
    private static final int SPEAKER = 0, COIL = 1, VIBRATE = 2, NFC = 3, BLUETOOTH = 4;
    private static final String[] NAMES = {"Speaker", "Home-made coil", "Vibration motor", "NFC", "Bluetooth"};
    private static final int RADIO_MIN_MS = 200;

    private final boolean[] active = new boolean[5];
    private final Button[] buttons = new Button[5];
    private final Tone speaker = new Tone(), coil = new Tone();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private int onMs = 500, offMs = 500, runSec = 0, strength = 40;
    private double hz = 440;
    private boolean phaseOn;
    private long nextAt;

    private AudioManager audio;
    private Vibrator vibrator;
    private NfcAdapter nfc;
    private BluetoothLeAdvertiser advertiser;
    private final AdvertiseCallback advertiseCallback = new AdvertiseCallback() {
        @Override public void onStartFailure(int errorCode) {
            toast("Bluetooth could not transmit (error " + errorCode + ")");
            turnOff(BLUETOOTH);
        }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            phaseOn = !phaseOn;
            int length = phaseOn ? effective(onMs) : effective(offMs);
            if (active[VIBRATE] && phaseOn) {
                vibrator.vibrate(VibrationEffect.createOneShot(length, Math.max(1, strength * 255 / 100)));
            }
            if (active[NFC]) nfcField(phaseOn);
            if (active[BLUETOOTH]) bluetooth(phaseOn);
            nextAt += length;
            handler.postAtTime(this, nextAt);
        }
    };

    private final Runnable timeUp = this::stopAll;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        audio = getSystemService(AudioManager.class);
        vibrator = getSystemService(VibratorManager.class).getDefaultVibrator();
        nfc = NfcAdapter.getDefaultAdapter(this);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        buildScreen();
        audio.registerAudioDeviceCallback(new AudioDeviceCallback() {
            @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] removed) {
                if (active[COIL] && plugged() == null) turnOff(COIL);
            }
        }, handler);
    }

    @Override protected void onPause() {
        stopAll();
        super.onPause();
    }

    private void buildScreen() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        root.setPadding(pad, pad * 2, pad, pad);

        for (int i = 0; i < NAMES.length; i++) {
            final int mode = i;
            buttons[i] = new Button(this);
            buttons[i].setOnClickListener(v -> toggle(mode));
            root.addView(buttons[i]);
            paint(i);
        }

        slider(root, 199, 48, p -> { onMs = 20 + p * 10; push(); }, () -> "On: " + onMs + " ms");
        slider(root, 199, 48, p -> { offMs = 20 + p * 10; push(); }, () -> "Off: " + offMs + " ms");
        // Logarithmic pitch, 20 Hz to 20 kHz
        slider(root, 1000, 447, p -> { hz = 20 * Math.pow(1000, p / 1000.0); push(); },
                () -> "Pitch (speaker, coil): " + Math.round(hz) + " Hz");
        slider(root, 100, 40, p -> { strength = p; push(); }, () -> "Strength: " + strength + "%");
        slider(root, 120, 0, p -> { runSec = p; restartTimer(); },
                () -> runSec == 0 ? "Run: until stopped" : "Run: " + runSec + " s");

        Button stop = new Button(this);
        stop.setText("Stop all");
        stop.setOnClickListener(v -> stopAll());
        root.addView(stop);

        Button howTo = new Button(this);
        howTo.setText("Coil how-to");
        howTo.setOnClickListener(v -> showHowTo());
        root.addView(howTo);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(root);
        setContentView(scroll);
    }

    private interface Label { String get(); }

    private void slider(LinearLayout root, int max, int start, IntConsumer apply, Label label) {
        TextView text = new TextView(this);
        text.setTextSize(16);
        SeekBar bar = new SeekBar(this);
        bar.setMax(max);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int p, boolean fromUser) {
                apply.accept(p);
                text.setText(label.get());
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        root.addView(text);
        root.addView(bar);
        bar.setProgress(start);
        apply.accept(start);
        text.setText(label.get());
    }

    /** Radios cannot switch very fast, so they set a floor on the shared clock. */
    private int effective(int ms) {
        return (active[NFC] || active[BLUETOOTH]) ? Math.max(ms, RADIO_MIN_MS) : ms;
    }

    private void push() {
        for (Tone t : new Tone[]{speaker, coil}) {
            t.onMs = effective(onMs);
            t.offMs = effective(offMs);
            t.hz = hz;
            t.level = strength / 100.0;
        }
    }

    private void toggle(int mode) {
        if (active[mode]) { turnOff(mode); return; }
        if (!ready(mode)) return;
        active[mode] = true;
        paint(mode);
        restartClock();
        restartTimer();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private boolean ready(int mode) {
        if (mode == COIL && plugged() == null) { showHowTo(); return false; }
        if (mode == VIBRATE && !vibrator.hasVibrator()) { toast("No vibration motor found"); return false; }
        if (mode == NFC) {
            if (nfc == null) { toast("This phone has no NFC"); return false; }
            if (!nfc.isEnabled()) {
                toast("Turn NFC on, then come back");
                startActivity(new Intent(Settings.ACTION_NFC_SETTINGS));
                return false;
            }
        }
        if (mode == BLUETOOTH) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.BLUETOOTH_ADVERTISE}, 1);
                return false;
            }
            BluetoothAdapter adapter = getSystemService(BluetoothManager.class).getAdapter();
            advertiser = (adapter != null && adapter.isEnabled()) ? adapter.getBluetoothLeAdvertiser() : null;
            if (advertiser == null) { toast("Turn Bluetooth on first"); return false; }
        }
        return true;
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) toast("Allowed. Tap Bluetooth again");
    }

    private void turnOff(int mode) {
        if (!active[mode]) return;
        active[mode] = false;
        paint(mode);
        if (mode == SPEAKER) speaker.stop();
        if (mode == COIL) coil.stop();
        if (mode == VIBRATE) vibrator.cancel();
        if (mode == NFC) nfcReset();
        if (mode == BLUETOOTH) bluetooth(false);
        restartClock();
    }

    private void stopAll() {
        for (int i = 0; i < active.length; i++) turnOff(i);
        handler.removeCallbacks(timeUp);
    }

    /** Restarts every active output together so they stay in step. */
    private void restartClock() {
        handler.removeCallbacks(tick);
        vibrator.cancel();
        speaker.stop();
        coil.stop();
        boolean any = false;
        for (boolean a : active) any |= a;
        if (!any) {
            handler.removeCallbacks(timeUp);
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            return;
        }
        push();
        if (active[SPEAKER]) speaker.start(find(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER));
        if (active[COIL]) coil.start(plugged());
        phaseOn = false;
        nextAt = SystemClock.uptimeMillis();
        tick.run();
    }

    private void restartTimer() {
        handler.removeCallbacks(timeUp);
        for (boolean a : active) {
            if (a && runSec > 0) { handler.postDelayed(timeUp, runSec * 1000L); return; }
        }
    }

    private AudioDeviceInfo find(int... types) {
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            for (int type : types) if (d.getType() == type) return d;
        }
        return null;
    }

    private AudioDeviceInfo plugged() {
        return find(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE);
    }

    private void nfcField(boolean on) {
        if (Build.VERSION.SDK_INT >= 35) {
            int poll = on ? NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B
                    | NfcAdapter.FLAG_READER_NFC_F | NfcAdapter.FLAG_READER_NFC_V
                    : NfcAdapter.FLAG_READER_DISABLE;
            nfc.setDiscoveryTechnology(this, poll, NfcAdapter.FLAG_LISTEN_DISABLE);
        } else if (on) {
            nfc.enableReaderMode(this, tag -> { }, NfcAdapter.FLAG_READER_NFC_A, null);
        } else {
            nfc.disableReaderMode(this);
        }
    }

    private void nfcReset() {
        if (Build.VERSION.SDK_INT >= 35) nfc.resetDiscoveryTechnology(this);
        else nfc.disableReaderMode(this);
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
            toast("Bluetooth stopped");
        }
    }

    private void paint(int mode) {
        buttons[mode].setText(NAMES[mode] + (active[mode] ? ": ON" : ""));
        buttons[mode].setTextColor(active[mode] ? Color.GREEN : Color.WHITE);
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
                        + "Test: hold a small magnet near the coil and feel or hear it buzz.\n\n"
                        + "Never connect the coil to a battery, charger or wall power while it is plugged into the phone.")
                .setPositiveButton("OK", null)
                .show();
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
