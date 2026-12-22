package site.referralmarket.fieldplay;

import android.content.Context;
import android.content.Intent;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;

/**
 * A plug-in radio receiver (RTL-SDR dongle). The separate "Rtl-sdr driver" app runs the
 * hardware and hands the samples over on this phone; this only measures how loud they are.
 */
final class Radio {
    interface Listener { void level(float db); void stopped(String why); }

    static final double[] BANDS = {315.0, 433.92, 915.0};
    private static final int PORT = 14423, RATE = 1024000;

    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile boolean running;
    private volatile OutputStream commands;
    int band = 1;

    Radio(Listener listener) { this.listener = listener; }

    static boolean plugged(Context context) {
        UsbManager usb = context.getSystemService(UsbManager.class);
        if (usb == null) return false;
        for (UsbDevice d : usb.getDeviceList().values()) {
            if (d.getVendorId() == 0x0bda && (d.getProductId() == 0x2832 || d.getProductId() == 0x2838)) return true;
        }
        return false;
    }

    /** Opens the driver app. Call connect() once it answers OK. */
    static Intent driver() {
        return new Intent(Intent.ACTION_VIEW, Uri.parse("iqsrc://-a 127.0.0.1 -p " + PORT + " -s " + RATE));
    }

    boolean running() { return running; }

    String label() { return BANDS[band] + " MHz"; }

    private int hertz() { return (int) Math.round(BANDS[band] * 1e6) + 100000; } // keeps the signal off the centre spike

    void connect() {
        if (running) return;
        running = true;
        new Thread(() -> {
            String why = "The radio stopped";
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress("127.0.0.1", PORT), 3000);
                socket.setSoTimeout(3000);
                DataInputStream in = new DataInputStream(socket.getInputStream());
                commands = socket.getOutputStream();
                in.readFully(new byte[12]); // greeting
                command(0x02, RATE);
                command(0x01, hertz());
                command(0x03, 0); // automatic gain
                byte[] block = new byte[16384];
                double loudest = -100;
                int blocks = 0;
                while (running) {
                    in.readFully(block);
                    double sum = 0;
                    for (byte b : block) { double v = (b & 255) - 127.5; sum += v * v; }
                    loudest = Math.max(loudest, 10 * Math.log10(sum / block.length + 1e-9));
                    if (++blocks == 12) { // about a tenth of a second
                        float db = (float) loudest;
                        handler.post(() -> { if (running) listener.level(db); });
                        loudest = -100;
                        blocks = 0;
                    }
                }
            } catch (IOException e) {
                why = "Radio: " + e.getMessage();
            }
            commands = null;
            String reason = why;
            handler.post(() -> { if (running) { running = false; listener.stopped(reason); } });
        }).start();
    }

    void nextBand() {
        band = (band + 1) % BANDS.length;
        if (running) new Thread(() -> command(0x01, hertz())).start();
    }

    private synchronized void command(int code, int value) {
        OutputStream out = commands;
        if (out == null) return;
        try {
            out.write(ByteBuffer.allocate(5).put((byte) code).putInt(value).array());
        } catch (IOException ignored) { } // the read loop notices a dead connection
    }

    void stop() { running = false; }
}
