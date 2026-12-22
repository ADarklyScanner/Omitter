package site.referralmarket.fieldplay;

import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioTrack;

/** A pulsed sine wave. Pulses are counted in samples, so audio timing is exact. */
final class Tone {
    private static final int RATE = 48000;
    volatile int onMs = 200, offMs = 200;
    volatile double hz = 440, level = 0.4;
    private volatile boolean running;
    private Thread thread;

    void start(AudioDeviceInfo device) {
        stop();
        int min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
        final AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(min)
                .build();
        if (device != null) track.setPreferredDevice(device);
        running = true;
        thread = new Thread(() -> {
            short[] buf = new short[256];
            double angle = 0, gain = 0;
            long n = 0;
            track.play();
            while (running) {
                long on = onMs * (RATE / 1000L);
                long period = on + offMs * (RATE / 1000L);
                for (int i = 0; i < buf.length; i++, n++) {
                    if (n >= period) n = 0;
                    double target = n < on ? level : 0;
                    gain += Math.max(-0.01, Math.min(0.01, target - gain)); // no hard clicks
                    angle = (angle + 2 * Math.PI * hz / RATE) % (2 * Math.PI);
                    buf[i] = (short) (Math.sin(angle) * gain * 32767);
                }
                if (track.write(buf, 0, buf.length) < 0) break;
            }
            track.release();
        });
        thread.start();
    }

    void stop() {
        running = false;
        if (thread != null) {
            try { thread.join(500); } catch (InterruptedException ignored) { }
            thread = null;
        }
    }
}
