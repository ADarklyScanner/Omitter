package site.referralmarket.liminalmap;

import android.annotation.SuppressLint;
import android.content.Context;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.os.SystemClock;

/**
 * The sound side of the phone that stays put: chirps back about once a second, times the walking phone's chirps
 * against its own, and says what it reads where it lies. The sound itself is never kept.
 */
final class Stays {
    interface Listener {
        /** before: samples from the walker's chirp to ours. */
        void heard(double before);
        void readings(double magnetic, double sound);
        void trouble(String what);
    }

    private final Context context;
    private final Listener listener;
    private final AudioManager audio;
    private volatile Chirp chirp; // the walker's, or null to keep quiet
    private volatile boolean running;
    private volatile double magnetic = Double.NaN;
    private Thread thread;
    private int volumeBefore = -1;

    Stays(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        audio = context.getSystemService(AudioManager.class);
    }

    private final SensorEventListener field = new SensorEventListener() {
        @Override public void onSensorChanged(SensorEvent e) {
            double now = Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]);
            magnetic = Double.isNaN(magnetic) ? now : magnetic + (now - magnetic) * 0.05;
        }
        @Override public void onAccuracyChanged(Sensor sensor, int accuracy) { }
    };

    void start() {
        if (running) return;
        running = true;
        SensorManager sensors = context.getSystemService(SensorManager.class);
        Sensor m = sensors.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
        if (m != null) sensors.registerListener(field, m, SensorManager.SENSOR_DELAY_UI);
        thread = new Thread(this::run, "stays");
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
    }

    /** The chirp the walking phone is using now, or null while it isn't chirping. */
    void listenFor(Chirp c) {
        if (c == null || chirp == null || !chirp.name.equals(c.name)) chirp = c;
    }

    void stop() {
        running = false;
        context.getSystemService(SensorManager.class).unregisterListener(field);
        if (thread != null) try { thread.join(1500); } catch (InterruptedException ignored) { }
        thread = null;
    }

    private void run() {
        while (running) {
            Chirp c = chirp;
            if (c == null) { SystemClock.sleep(100); continue; }
            AudioRecord record = Ears.open(context);
            if (record == null) { listener.trouble("Can't use the microphone"); SystemClock.sleep(2000); continue; }
            AudioTrack track = null;
            try {
                if (Shared.busy(context)) volumeBefore = -1; // music or a car link is playing: leave its volume alone
                else {
                    volumeBefore = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
                    try { audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * 0.75f), 0); }
                    catch (SecurityException ignored) { } // do not disturb is on
                }
                record.startRecording();
                track = chirps(c);
                listen(record, c);
            } catch (IllegalStateException | UnsupportedOperationException e) {
                listener.trouble("The sound stopped. Is another app using the microphone?");
                SystemClock.sleep(1000);
            } finally {
                if (track != null) track.release();
                record.release();
                try { if (volumeBefore >= 0) audio.setStreamVolume(AudioManager.STREAM_MUSIC, volumeBefore, 0); } catch (SecurityException ignored) { }
                volumeBefore = -1;
            }
        }
    }

    /** One answer at the start of every beat, round and round. */
    private AudioTrack chirps(Chirp c) {
        Ranging.Tone tone = Ranging.answer(c);
        short[] loop = new short[Ranging.BEAT * 2];
        for (int i = 0; i < tone.length(); i++) loop[i * 2] = loop[i * 2 + 1] = (short) (tone.cos[i] * 28000);
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(Chirp.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(loop.length * 2).build();
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) t.setPreferredDevice(d);
        }
        t.write(loop, 0, loop.length);
        t.setLoopPoints(0, Ranging.BEAT, -1);
        t.play();
        return t;
    }

    @SuppressLint("MissingPermission")
    private void listen(AudioRecord record, Chirp c) {
        int channels = record.getChannelCount();
        short[] block = new short[Chirp.PERIOD / 4 * channels];
        Ranging.Stay[] ears = new Ranging.Stay[channels];
        double[] loud = new double[channels];
        long[] nearAt = {0};
        for (int m = 0; m < channels; m++) {
            int mic = m;
            ears[m] = new Ranging.Stay(c, new Ranging.Stay.Listener() {
                @Override public void heard(double before) {
                    long now = SystemClock.elapsedRealtime();
                    if (channels == 1 || mic == louder(loud)) {
                        nearAt[0] = now;
                        listener.heard(before);
                    } else if (now - nearAt[0] > 2500) { // the near one can't hear the other phone, but this one can
                        listener.heard((before - Ranging.FAR_MIC + Ranging.PERIOD) % Ranging.PERIOD);
                    }
                }
                @Override public void own(double loudness) { loud[mic] = loudness; }
            });
        }
        double squares = 0;
        long samples = 0, said = SystemClock.elapsedRealtime();
        while (running && chirp == c) {
            int n = record.read(block, 0, block.length);
            if (n <= 0) throw new IllegalStateException();
            for (int i = 0; i < n; i += channels) { squares += (double) block[i] * block[i]; samples++; }
            for (int m = 0; m < channels; m++) ears[m].feed(block, m, channels, n / channels); // the nearer microphone speaks first
            if (SystemClock.elapsedRealtime() - said > 1000) {
                said = SystemClock.elapsedRealtime();
                listener.readings(magnetic, 10 * Math.log10(squares / Math.max(1, samples) + 1));
                squares = 0;
                samples = 0;
            }
        }
    }

    private static int louder(double[] of) { return of[1] > of[0] ? 1 : 0; }
}
