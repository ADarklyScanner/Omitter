package site.referralmarket.liminalmap;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;
import java.util.zip.GZIPOutputStream;

/** One map: opened from a file, being walked, or both when a walk is added to an old map. */
final class Session {
    static Session current; // outlives the screen, so walking goes on in a pocket

    volatile Mapper.Picture picture = new Mapper.Picture();
    volatile String status = "";
    volatile boolean walking, ready;
    private final Context context;
    private final HandlerThread thread = new HandlerThread("map");
    private final Handler handler;
    private final Handler screen = new Handler(Looper.getMainLooper());
    private Mapper mapper = new Mapper();
    private Mapper.Picture full = new Mapper.Picture();
    private Writer out;
    private Senses senses;
    private long started, fullAt, fullTook;
    private boolean deaf, pocket, tilted;
    private long flushed;
    String record; // the timeline kept alongside this walk
    private final Coach coach = new Coach();

    /** How the phone is held right now, or null when that doesn't matter. */
    float[] held() { return walking && senses != null && !pocket ? senses.held : null; }

    boolean camera() { return senses != null && senses.usesCamera(); }

    /** The camera is on and sees only black. */
    boolean blind() { return walking && !pocket && senses != null && senses.blind(); }

    /** Puts a name on a spot of a saved map, or takes it off, and writes that into the map's file. */
    void name(File map, String line, Runnable done) {
        handler.post(() -> {
            mapper.line(line);
            redraw(true);
            if (!Maps.add(context, map, line)) status = "Couldn't save that name";
            screen.post(done);
        });
    }

    Session(Context context) {
        this.context = context.getApplicationContext();
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    /** Reads a map back, one line at a time, the way it was walked. */
    void open(InputStream from) {
        handler.post(() -> {
            Lines.read(from, mapper::line);
            redraw(true);
            ready = true;
        });
    }

    /** old is the map to add to, or null for a new one. */
    void walk(File old, int chirps, boolean camera) {
        walking = true;
        ready = true;
        record = Walks.home == null ? null : Walks.home.walkBegan();
        started = SystemClock.elapsedRealtime();
        senses = new Senses(context, handler, chirps, camera, new Senses.Listener() {
            @Override public void line(String line) { if (walking) mapper.line(line); }
            @Override public void state(boolean cannotHear, boolean inPocket, boolean unsure) { deaf = cannotHear; pocket = inPocket; tilted = unsure; }
        });
        handler.post(() -> {
            try {
                out = new OutputStreamWriter(new GZIPOutputStream(new FileOutputStream(Maps.unfinished(context)), 4096, true), StandardCharsets.UTF_8);
                if (old != null) Lines.read(new FileInputStream(old), line -> { write(line); mapper.line(line); });
            } catch (IOException e) {
                status = "No room to save this walk";
            }
            mapper.log = this::write;
            if (old != null) mapper.line(Mapper.again());
            write(Mapper.header(version()));
            write("I\t" + Build.MANUFACTURER + " " + Build.MODEL + "\tAndroid " + Build.VERSION.RELEASE);
            senses.start(started);
            tick.run();
        });
    }

    private String version() {
        try { return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName; }
        catch (PackageManager.NameNotFoundException e) { return "?"; }
    }

    private void write(String line) {
        if (out == null) return;
        try {
            out.write(line);
            out.write('\n');
            long now = SystemClock.elapsedRealtime();
            if (now - flushed > 5000) { out.flush(); flushed = now; } // so a crash loses seconds, not the walk
        } catch (IOException e) {
            status = "No room to save this walk";
            out = null;
        }
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!walking) return;
            long now = SystemClock.elapsedRealtime();
            // the full picture takes longer as the map grows, so it is drawn less often; nobody is looking in a pocket
            boolean all = now - fullAt > Math.max(pocket ? 15000 : 1500, fullTook * 6);
            redraw(all);
            status = say();
            handler.postDelayed(this, 200);
        }
    };

    /** The app went off screen, or came back. */
    void hide(boolean is) { if (walking && senses != null) senses.hide(is); }

    /** Everything being recorded this moment, one to a line. */
    String[] now() {
        Mapper.Picture p = picture;
        Senses s = senses;
        if (s == null) return new String[0];
        String off = "off in a pocket", none = deaf ? "can't hear" : "listening";
        String eye = s.usesCamera() ? s.seeing ? "following" : pocket ? off : "not following" : "off";
        String[] lines = {
                "Camera\t" + eye,
                "Echoes\t" + (pocket ? off : deaf ? none : p.echoes + " caught"),
                "Wall taps\t" + (p.taps.length == 0 ? "none yet" : p.taps.length / 3 + " marked"),
                "Magnetic\t" + Math.round(p.strengthNow) + " µT",
                "Hum\t" + String.format(java.util.Locale.US, "%.1f µT", p.humNow),
                "Sound\t" + (pocket ? off : deaf ? none : Math.round(p.soundNow) + " dB"),
                "Too high to hear\t" + (pocket ? off : deaf ? none : Math.round(p.highNow) + " dB"),
                "Wi-Fi\t" + (!s.wifiTrouble.isEmpty() && (p.wifiNow == 0 || !s.wifiTrouble.startsWith("waiting")) ? s.wifiTrouble : p.wifiNow == 0 ? "scanning" : p.wifiNow + (p.wifiNow == 1 ? " network" : " networks")),
                "Bluetooth\t" + (!s.bluetoothTrouble.isEmpty() ? s.bluetoothTrouble : p.bluetoothNow == 0 ? "scanning" : p.bluetoothNow + (p.bluetoothNow == 1 ? " device" : " devices")),
                "Cell\t" + (p.cellNow == 0 ? "no reading" : Math.round(p.cellNow) + " dBm")};
        Pairing two = Pairing.current;
        if (two != null && !two.stays) {
            lines = java.util.Arrays.copyOf(lines, lines.length + 1);
            lines[lines.length - 1] = "Other phone\t" + (pocket ? off : two.say());
        }
        return lines;
    }

    private String say() {
        Senses s = senses;
        if (!s.works) return "This phone has no turn sensor, so it can't make maps";
        if (pocket) return "In your pocket. Chirps are off, still mapping";
        if (s.waiting()) return s.eyeTrouble.isEmpty() ? "Starting the camera" : s.eyeTrouble;
        if (outputs) return "Standing still, so your outputs are on. Walk to carry on mapping";
        if (picture.strengthNow > 100) return "A magnet is close, so the map's compass may be off. Move away from it";
        if (!s.trying().isEmpty()) return s.trying();
        if (deaf) return "Can't hear its own chirps. Is something covering the bottom edge?";
        if (s.usesCamera() && !s.seeing && !s.eyeTrouble.isEmpty()) return s.eyeTrouble + "\nGoing by your steps for now";
        if (tilted) return "The magnetic sensor is off. Wave the phone in a figure 8";
        Mapper.Picture p = picture;
        if (p.steps == 0) return p.echoes < 20 ? "Point the bottom edge at the walls" : "Good. Now walk, and stop every few steps to point around";
        String walked = Math.round(p.metres * 3.281) + " ft walked";
        String hint = coach.say(SystemClock.elapsedRealtime(), s.held, p.metres);
        if (!hint.isEmpty()) return walked + "\n" + hint;
        return p.laps > 0 ? walked + ", lined up with earlier laps " + p.laps + (p.laps == 1 ? " time" : " times") : walked;
    }

    private void redraw(boolean all) {
        long t = SystemClock.elapsedRealtime();
        Mapper.Picture p = mapper.picture(all);
        if (all) { full = p; fullAt = SystemClock.elapsedRealtime(); fullTook = fullAt - t; }
        else p.borrow(full);
        picture = p;
    }

    boolean stirring() {
        Senses s = senses;
        return s != null && s.stirring();
    }

    private volatile boolean outputs; // the phone's own are running

    void quiet(boolean on) {
        outputs = on;
        Senses s = senses;
        if (s != null) s.quiet(on);
    }

    /** True while walking or turning, and for a few seconds after, while readings settle. */
    boolean moving() {
        Senses s = senses;
        return s != null && SystemClock.elapsedRealtime() - s.movedAt < 4000;
    }

    void readings(String pairs) {
        handler.post(() -> {
            Senses s = senses;
            if (walking && s != null && !s.waiting()) mapper.line(Mapper.values(SystemClock.elapsedRealtime() - started, pairs));
        });
    }

    void change(long moment, String text) {
        handler.post(() -> {
            Senses s = senses;
            if (walking && s != null) mapper.line(Mapper.change(SystemClock.elapsedRealtime() - started, moment, text));
        });
    }

    void classic(String address, int strength, String name) {
        Senses s = senses;
        if (s != null) s.classic(address, strength, name);
    }

    /** Picks the one device to show. */
    void choose(String id) {
        handler.post(() -> { mapper.chosen = id; redraw(true); });
    }

    /** Ends the walk. done gets the finished file, or null when there was nothing worth keeping. */
    void stop(Consumer<File> done) {
        if (!walking) return;
        walking = false;
        if (Walks.home != null) Walks.home.walkEnded();
        handler.post(() -> {
            handler.removeCallbacks(tick);
            senses.stop();
            write("I\t" + senses.about() + "\tunreadable lines " + mapper.unread());
            redraw(true);
            File file = null;
            try {
                if (out != null) out.close();
                if (picture.steps > 0 || picture.echoes > 0) file = Maps.unfinished(context);
            } catch (IOException ignored) { }
            out = null;
            mapper.log = line -> { };
            File result = file;
            screen.post(() -> done.accept(result));
        });
    }

    void close() { thread.quitSafely(); }
}
