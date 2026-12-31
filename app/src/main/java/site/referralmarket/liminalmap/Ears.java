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
    interface Listener {
        void ping(long elapsedMs, double quiet, double high, byte[] profile);
        /** The same with what the other microphone heard of it, or null. */
        default void ping(long elapsedMs, double quiet, double high, byte[] profile, byte[] other) { ping(elapsedMs, quiet, high, profile); }
        void deaf(boolean is);
        /** Another phone's chirp, this many samples after ours. */
        default void other(long elapsedMs, double after) { }
        /** The chirp now going out, or null when it has stopped. */
        default void chose(Chirp chirp) { }
    }

    private final Context context;
    static final int AUTO = 0, SILENT = 1, AUDIBLE = 2, WIDE = 3;
    /** Where the wall test keeps its pick. */
    static final String PICKED = "picked chirp";
    private static final double CLEAR_ENOUGH = 45; // below this the pick from another place isn't holding up
    /** Said while the chirps are being tried, otherwise empty. */
    volatile String trying = "";
    /** For a close look: everything heard over a few chirps, from the microphone next to the speaker and from the other one, or null. */
    interface Raw { void block(double[] near, double[] far); }
    private Raw raw;
    private final int wanted;
    private Chirp only; // when two phones have to use the same one
    private volatile Ranging.Tone answer;
    private volatile Sonar listening;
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

    /** For linking up with another phone: this chirp and no other. */
    Ears(Context context, Chirp only, Listener listener) {
        this(context, AUTO, listener);
        this.only = chirp = only;
    }

    /** The other phone's chirp, to be listened for between the echoes, or null. */
    void answer(Ranging.Tone them) {
        answer = them;
        Sonar s = listening;
        if (s != null) s.answer = them;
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
        boolean held = false; // the microphone is ours while this is not resting
        while (running) {
            if (resting) {
                if (held) { Mic.let(); held = false; }
                SystemClock.sleep(100);
                continue;
            }
            if (!held) { Mic.hold(); held = true; }
            AudioRecord record = open(context);
            if (record == null) { listener.deaf(true); SystemClock.sleep(1000); continue; }
            loud();
            total = 0;
            try {
                record.startRecording();
                if (!chosen) choose(record);
                chirpFrom(side);
                if (raw != null) hand(record);
                else {
                    listener.chose(chirp);
                    listen(record);
                }
            } catch (IllegalStateException e) {
                listener.deaf(true);
                SystemClock.sleep(500);
            } finally {
                listening = null;
                listener.chose(null);
                quiet();
                record.release();
            }
        }
        if (held) Mic.let();
    }

    @SuppressLint("MissingPermission") // checked before a walk starts
    static AudioRecord open(Context context) {
        if (!Phone.granted(context, android.Manifest.permission.RECORD_AUDIO)) return null;
        int[] sources = {MediaRecorder.AudioSource.UNPROCESSED, MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC};
        for (int channels : new int[]{AudioFormat.CHANNEL_IN_STEREO, AudioFormat.CHANNEL_IN_MONO}) {
            for (int source : sources) {
                int min = AudioRecord.getMinBufferSize(Chirp.RATE, channels, AudioFormat.ENCODING_PCM_16BIT);
                if (min <= 0) continue;
                try {
                    AudioRecord r = new AudioRecord(source, Chirp.RATE, channels, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, Chirp.RATE));
                    if (r.getState() == AudioRecord.STATE_INITIALIZED) { Shared.ownMic(context, r); return r; }
                    r.release();
                } catch (IllegalArgumentException | UnsupportedOperationException ignored) { }
            }
        }
        return null;
    }

    private void loud() {
        // Music or a car link is playing: leave its focus and volume alone. The chirp is on the phone's own speaker and mixes in.
        if (Shared.busy(context)) { volumeBefore = -1; focus = null; return; }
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
        for (int i = 0; i < Chirp.LENGTH; i++) loop[i * 2 + which] = (short) (chirp.cos[i] * (chirp.name.equals("wide") ? 18000 : 30000));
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

    /** A chirp on the speaker and microphone that suit it. */
    private static final class Try {
        Chirp chirp;
        int side, mic;
        Tuning.Heard heard;
    }

    /** Goes through the chirps and keeps the one that does best where the phone is now. */
    private void choose(AudioRecord record) {
        StringBuilder said = new StringBuilder();
        Try best;
        if (raw != null || only != null) best = tryOut(record, chirp, 0, 1, said); // a close look, or a link-up, has its own
        else {
            Chirp kept = Tuning.named(context.getSharedPreferences("settings", Context.MODE_PRIVATE).getString(PICKED, ""));
            boolean allowed = kept != null && (wanted != SILENT || kept.lowHz >= 17500);
            trying = "Testing the chirp";
            best = allowed ? tryOut(record, kept, 0, 1, said) : null; // what the wall test picked
            if (best == null || best.heard.clear < CLEAR_ENOUGH) {
                int of = Tuning.silent().size() + (wanted == SILENT ? 0 : Tuning.audible().size());
                best = scan(record, Tuning.silent(), 0, of, said);
                if (wanted == AUDIBLE || wanted == AUTO && best.heard.clear < Tuning.CLEAR) {
                    Try loud = scan(record, Tuning.audible(), Tuning.silent().size(), of, said);
                    // asked for, the best wins outright; otherwise one you can hear has to be clearly better
                    if (loud.heard.clear > best.heard.clear + (wanted == AUDIBLE ? 0 : 3)) best = loud;
                }
            }
        }
        chirp = best.chirp;
        side = best.side;
        mic = best.mic;
        chosen = best.heard.direct > 0 && running && !resting;
        trying = "";
        about = said.toString();
    }

    /** The best of these by how clearly each hears itself. Both speakers are tried for the first, then the one that won. */
    private Try scan(AudioRecord record, List<Chirp> these, int done, int of, StringBuilder said) {
        Try best = null;
        int speaker = -1;
        for (Chirp c : these) {
            trying = "Trying chirps, " + ++done + " of " + of;
            Try t = tryOut(record, c, speaker < 0 ? 0 : speaker, speaker < 0 ? 1 : speaker, said);
            if (speaker < 0 && t.heard.direct > 0) speaker = t.side;
            if (best == null || t.heard.clear > best.heard.clear) best = t;
        }
        return best;
    }

    /** One chirp on these speakers, heard by each microphone. The strongest pairing speaks for it. */
    private Try tryOut(AudioRecord record, Chirp c, int from, int to, StringBuilder said) {
        int channels = record.getChannelCount();
        short[] skip = new short[Chirp.RATE * 4 / 10 * channels], heard = new short[Chirp.RATE * 8 / 10 * channels];
        Try best = new Try();
        best.chirp = c;
        best.side = from;
        best.heard = new Tuning.Heard(0, 0, 0, 0);
        chirp = c;
        for (int s = from; s <= to && running && !resting; s++) {
            chirpFrom(s);
            fill(record, skip);
            fill(record, heard);
            for (int m = 0; m < channels; m++) {
                Tuning.Heard h = Tuning.judge(c, heard, m, channels, heard.length / channels);
                if (h.pings < 3) continue;
                said.append(c.name).append(" speaker ").append(s).append(" mic ").append(m).append(": ")
                        .append(Math.round(h.direct)).append(", ").append(Math.round(h.clear)).append(" dB; ");
                if (h.direct > best.heard.direct) { best.heard = h; best.side = s; best.mic = m; }
            }
        }
        return best;
    }

    /** How the wall test is going. Called from its own thread. */
    interface Test {
        void step(int at, int of);
        /** best is null when no chirp heard the wall. */
        void done(Chirp best);
        void failed();
    }

    /**
     * With the bottom edge toward a bare wall about 3 ft off, tries every chirp the setting allows and remembers
     * the one whose echo comes back best. stop() ends it early.
     */
    void test(Test test) {
        running = true;
        thread = new Thread(() -> {
            Mic.hold();
            AudioRecord record = open(context);
            if (record == null) { Mic.let(); test.failed(); return; }
            loud();
            try {
                record.startRecording();
                List<Chirp> all = new ArrayList<>(Tuning.silent());
                if (wanted != SILENT) all.addAll(Tuning.audible());
                StringBuilder said = new StringBuilder();
                Chirp best = null, unheard = null;
                double most = Tuning.WALL, mostQuiet = Tuning.WALL;
                int channels = record.getChannelCount(), at = 0;
                short[] skip = new short[Chirp.RATE * 4 / 10 * channels], heard = new short[Chirp.RATE * 8 / 10 * channels];
                for (Chirp c : all) {
                    if (!running) return;
                    test.step(++at, all.size());
                    chirp = c;
                    for (int s = 0; s < 2 && running; s++) {
                        chirpFrom(s);
                        fill(record, skip);
                        fill(record, heard);
                        for (int m = 0; m < channels; m++) {
                            Tuning.Heard h = Tuning.judge(c, heard, m, channels, heard.length / channels);
                            if (h.pings < 3) continue;
                            said.append(c.name).append(' ').append(s).append(m).append(": ").append(Math.round(h.wall)).append(" dB; ");
                            if (h.wall >= most) { most = h.wall; best = c; }
                            if (c.lowHz >= 17500 && h.wall >= mostQuiet) { mostQuiet = h.wall; unheard = c; }
                        }
                    }
                }
                if (!running) return;
                // left on automatic, one nobody hears is kept as long as it finds the wall
                if (wanted == AUTO && unheard != null) best = unheard;
                about = said.toString();
                context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString(PICKED, best == null ? "" : best.name).apply();
                test.done(best);
            } catch (IllegalStateException e) {
                test.failed();
            } finally {
                quiet();
                record.release();
                Mic.let();
            }
        }, "chirp test");
        thread.start();
    }

    private void fill(AudioRecord record, short[] into) {
        for (int at = 0; at < into.length && running; ) {
            int n = record.read(into, at, into.length - at);
            if (n <= 0) throw new IllegalStateException();
            pass(into, at, n, record.getChannelCount());
            at += n;
            total += n / record.getChannelCount();
        }
    }

    private short[] some = new short[0];

    /** Shares what was just read, from the microphone farther from the speaker when there are two. */
    private void pass(short[] block, int from, int count, int channels) {
        if (Mic.tap == null) return;
        if (from > 0) {
            if (some.length < count) some = new short[count];
            System.arraycopy(block, from, some, 0, count);
            block = some;
        }
        Mic.pass(block, count, channels, channels - 1 - Math.min(mic, channels - 1), chirp.lowHz);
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
                ping(at, direct, quiet, high, profile, null);
            }
            @Override public void ping(long at, double direct, double quiet, double high, byte[] profile, byte[] other) {
                if (silent[0] > 6) listener.deaf(false);
                silent[0] = 0;
                listener.ping(first[0] + at * 1000 / Chirp.RATE, quiet, high, profile, other);
            }
            @Override public void deaf() { if (++silent[0] == 7) listener.deaf(true); }
            @Override public void other(long at, double after) { listener.other(first[0] + at * 1000 / Chirp.RATE, after); }
        });
        sonar.answer = answer;
        listening = sonar;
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
            pass(block, 0, n, channels);
            total += n / channels;
            first[0] = first[0] < 0 ? guess : first[0] + Math.round((guess - first[0]) * 0.05);
            sonar.feed(block, which, channels, n / channels, channels > 1 ? 1 - which : -1);
        }
    }

    private long total; // samples taken since this microphone was opened
}
