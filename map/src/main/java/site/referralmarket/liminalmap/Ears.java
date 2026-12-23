package site.referralmarket.liminalmap;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioFocusRequest;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTimestamp;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.SystemClock;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Chirps and listens. The sound itself is never kept, only how loud the echoes were. */
final class Ears {
    interface Listener { void ping(long elapsedMs, double quiet, double high, byte[] profile); void deaf(boolean is); }

    private final Context context;
    static final int AUTO = 0, SILENT = 1, AUDIBLE = 2, WIDE = 3;
    /** For a close look: everything heard over a few chirps, from the microphone next to the speaker and from the other one, or null. */
    interface Raw { void block(double[] near, double[] far); }
    private Raw raw;
    private final int wanted;
    private Chirp chirp = Chirp.silent();
    private final Listener listener;
    private final AudioManager audio;
    private volatile boolean running, resting;
    private Thread thread;
    private int side = 1, mic; // which speaker and which microphone sit closest together
    private boolean chosen;
    private AudioTrack track;
    private int volumeBefore = -1;
    private AudioFocusRequest focus;
    volatile String about = "";

    Ears(Context context, int wanted, Listener listener) {
        this.context = context;
        this.wanted = wanted;
        if (wanted == AUDIBLE) chirp = Chirp.audible();
        if (wanted == WIDE) chirp = Chirp.wide();
        this.listener = listener;
        audio = context.getSystemService(AudioManager.class);
    }

    Ears(Context context, boolean silent, Raw raw, Listener listener) {
        this(context, silent ? SILENT : WIDE, listener);
        this.raw = raw;
    }

    Chirp chirp() { return chirp; }

    void start() {
        if (running) return;
        running = true;
        thread = new Thread(this::run, "ears");
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
    }

    /** In a pocket there is nothing to hear, so the speaker and the microphone are let go. */
    void rest(boolean on) { resting = on; }

    void stop() {
        running = false;
        if (thread != null) try { thread.join(1500); } catch (InterruptedException ignored) { }
        thread = null;
    }

    private void run() {
        while (running) {
            if (resting) { SystemClock.sleep(100); continue; }
            AudioRecord record = open();
            if (record == null) { listener.deaf(true); SystemClock.sleep(1000); continue; }
            loud();
            total = 0;
            try {
                record.startRecording();
                if (!chosen) choose(record);
                chirpFrom(side);
                if (raw != null) hand(record); else listen(record);
            } catch (IllegalStateException e) {
                listener.deaf(true);
                SystemClock.sleep(500);
            } finally {
                quiet();
                record.release();
            }
        }
    }

    @SuppressLint("MissingPermission") // checked before a walk starts
    private AudioRecord open() {
        if (!Phone.granted(context, android.Manifest.permission.RECORD_AUDIO)) return null;
        int[] sources = {MediaRecorder.AudioSource.UNPROCESSED, MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC};
        for (int channels : new int[]{AudioFormat.CHANNEL_IN_STEREO, AudioFormat.CHANNEL_IN_MONO}) {
            for (int source : sources) {
                int min = AudioRecord.getMinBufferSize(Chirp.RATE, channels, AudioFormat.ENCODING_PCM_16BIT);
                if (min <= 0) continue;
                try {
                    AudioRecord r = new AudioRecord(source, Chirp.RATE, channels, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, Chirp.RATE));
                    if (r.getState() == AudioRecord.STATE_INITIALIZED) return r;
                    r.release();
                } catch (IllegalArgumentException | UnsupportedOperationException ignored) { }
            }
        }
        return null;
    }

    private void loud() {
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()).build();
        audio.requestAudioFocus(focus);
        try {
            volumeBefore = audio.getStreamVolume(AudioManager.STREAM_MUSIC);
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, Math.round(audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC) * 0.75f), 0);
        } catch (SecurityException e) { volumeBefore = -1; } // do not disturb is on
    }

    private void quiet() {
        hush();
        try { if (volumeBefore >= 0) audio.setStreamVolume(AudioManager.STREAM_MUSIC, volumeBefore, 0); } catch (SecurityException ignored) { }
        volumeBefore = -1;
        if (focus != null) audio.abandonAudioFocusRequest(focus);
        focus = null;
    }

    private void hush() {
        if (track != null) track.release();
        track = null;
    }

    private void chirpFrom(int which) {
        hush();
        short[] loop = new short[Chirp.PERIOD * 2];
        for (int i = 0; i < Chirp.LENGTH; i++) loop[i * 2 + which] = (short) (chirp.cos[i] * (wanted == WIDE ? 18000 : 30000));
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(Chirp.RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(loop.length * 2).build();
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) t.setPreferredDevice(d); // not the headphones
        }
        t.write(loop, 0, loop.length);
        t.setLoopPoints(0, Chirp.PERIOD, -1);
        t.play();
        track = t;
    }

    /** Tries both speakers with each microphone and keeps the pair that hears itself best. */
    private void choose(AudioRecord record) {
        StringBuilder said = new StringBuilder();
        double clear = tryOut(record, said);
        // echoes come back about 50 dB weaker than the chirp itself, so there has to be that much room above the noise
        if (wanted == AUTO && clear < 52 && running && !resting) {
            Chirp silent = chirp;
            int s = side, m = mic;
            chirp = Chirp.audible();
            if (tryOut(record, said) < clear + 3) { chirp = silent; side = s; mic = m; }
        }
        about = said.toString();
    }

    /** How far the chirp stands out above everything else, in dB. */
    private double tryOut(AudioRecord record, StringBuilder said) {
        int channels = record.getChannelCount();
        short[] skip = new short[Chirp.RATE * 4 / 10 * channels], heard = new short[Chirp.RATE * 8 / 10 * channels];
        double best = 0, clear = 0;
        for (int s = 0; s < 2 && running && !resting; s++) {
            chirpFrom(s);
            fill(record, skip);
            fill(record, heard);
            for (int m = 0; m < channels; m++) {
                List<Double> strength = new ArrayList<>(), room = new ArrayList<>();
                Sonar sonar = new Sonar(chirp, new Sonar.Listener() {
                    @Override public void ping(long at, double direct, double quiet, double high, byte[] profile) {
                        strength.add(direct);
                        byte[] tail = java.util.Arrays.copyOfRange(profile, profile.length - 60, profile.length);
                        double sum = 0;
                        for (byte b : tail) sum += Sonar.unpack(b) / tail.length;
                        room.add(-20 * Math.log10(sum + 1e-6));
                    }
                    @Override public void deaf() { }
                });
                sonar.feed(heard, m, channels, heard.length / channels);
                if (strength.size() < 3) continue;
                Collections.sort(strength);
                Collections.sort(room);
                double middle = strength.get(strength.size() / 2);
                said.append(chirp.name).append(" speaker ").append(s).append(" mic ").append(m).append(": ")
                        .append(Math.round(middle)).append(", ").append(Math.round(room.get(room.size() / 2))).append(" dB; ");
                if (middle > best) { best = middle; side = s; mic = m; clear = room.get(room.size() / 2); }
            }
        }
        chosen = best > 0 && !resting;
        return clear;
    }

    boolean audible() { return chirp.name.equals("audible"); }

    private void fill(AudioRecord record, short[] into) {
        for (int at = 0; at < into.length && running; ) {
            int n = record.read(into, at, into.length - at);
            if (n <= 0) throw new IllegalStateException();
            at += n;
            total += n / record.getChannelCount();
        }
    }

    private void hand(AudioRecord record) {
        int channels = record.getChannelCount(), which = Math.min(mic, channels - 1), n = Chirp.PERIOD * (Probe.BLOCK + 2);
        short[] all = new short[n * channels];
        while (running && !resting) {
            fill(record, all);
            double[] near = new double[n], far = channels > 1 ? new double[n] : null;
            for (int i = 0; i < n; i++) {
                near[i] = all[i * channels + which];
                if (far != null) far[i] = all[i * channels + 1 - which];
            }
            if (running) raw.block(near, far);
        }
    }

    private void listen(AudioRecord record) {
        int channels = record.getChannelCount(), which = Math.min(mic, channels - 1);
        short[] block = new short[Chirp.PERIOD / 4 * channels];
        // the microphone has been running for a while, so ask it which moment each sample belongs to
        AudioTimestamp stamp = new AudioTimestamp();
        long[] first = {-1};
        int[] silent = {0};
        Sonar sonar = new Sonar(chirp, new Sonar.Listener() {
            @Override public void ping(long at, double direct, double quiet, double high, byte[] profile) {
                if (silent[0] > 6) listener.deaf(false);
                silent[0] = 0;
                listener.ping(first[0] + at * 1000 / Chirp.RATE, quiet, high, profile);
            }
            @Override public void deaf() { if (++silent[0] == 7) listener.deaf(true); }
        });
        long read = 0;
        while (running && !resting) {
            int n = record.read(block, 0, block.length);
            if (n <= 0) throw new IllegalStateException();
            read += n / channels;
            long guess = SystemClock.elapsedRealtime() - read * 1000 / Chirp.RATE - 20;
            if (record.getTimestamp(stamp, AudioTimestamp.TIMEBASE_BOOTTIME) == AudioRecord.SUCCESS && stamp.nanoTime > 0) {
                // frames counted since the microphone started, which was before this began reading
                long now = SystemClock.elapsedRealtime(), newest = stamp.framePosition + (now - stamp.nanoTime / 1000000) * Chirp.RATE / 1000;
                long waiting = Math.max(0, Math.min(Chirp.RATE, newest - total - n / channels));
                guess = now - waiting * 1000 / Chirp.RATE - read * 1000 / Chirp.RATE;
            }
            total += n / channels;
            first[0] = first[0] < 0 ? guess : first[0] + Math.round((guess - first[0]) * 0.05);
            sonar.feed(block, which, channels, n / channels);
        }
    }

    private long total; // samples taken since this microphone was opened
}
