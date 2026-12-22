package site.referralmarket.fieldplay;

import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioTrack;

/** Pulsed sine waves. Pulses are counted in samples, so audio timing is exact. */
final class Tone {
    private static final int RATE = 48000;
    private volatile boolean running;
    private Thread thread;

    /** stereo: 0 one signal, 1 left and right together, 2 left and right taking turns. */
    void start(AudioDeviceInfo device, int onMs, int offMs, double hz, double rightHz, double level, int stereo) {
        stop();
        final int channels = stereo == 0 ? 1 : 2;
        int mask = channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        int min = AudioTrack.getMinBufferSize(RATE, mask, AudioFormat.ENCODING_PCM_16BIT);
        final AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setSampleRate(RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(mask).build())
                .setBufferSizeInBytes(min)
                .build();
        if (device != null) track.setPreferredDevice(device);
        running = true;
        thread = new Thread(() -> {
            short[] buf = new short[256 * channels];
            double[] angle = new double[2], gain = new double[2];
            long on = onMs * (RATE / 1000L), period = on + offMs * (RATE / 1000L), n = 0;
            boolean turn = false;
            track.play();
            while (running) {
                for (int i = 0; i < buf.length; i += channels, n++) {
                    if (n >= period) { n = 0; turn = !turn; }
                    for (int c = 0; c < channels; c++) {
                        boolean live = n < on && (stereo != 2 || turn == (c == 1));
                        double target = live ? level : 0;
                        gain[c] += Math.max(-0.01, Math.min(0.01, target - gain[c])); // no hard clicks
                        angle[c] = (angle[c] + 2 * Math.PI * (c == 0 ? hz : rightHz) / RATE) % (2 * Math.PI);
                        buf[i + c] = (short) (Math.sin(angle[c]) * gain[c] * 32767);
                    }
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
