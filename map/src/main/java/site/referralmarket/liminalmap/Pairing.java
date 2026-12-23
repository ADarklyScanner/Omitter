package site.referralmarket.liminalmap;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.Locale;

/**
 * The two-phone link, which outlives its screen so that walking can use it. One phone walks, one stays put.
 *
 * Between them: "c name" the chirp the walker is using ("c -" for none), "ok cm" it has the distance, from the
 * walker; "d n" samples from the walker's chirp to its own, "q magnetic sound" its readings, from the other.
 */
final class Pairing {
    static Pairing current;

    final boolean stays;
    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Link link;
    private final Ranging.Meter meter = new Ranging.Meter();
    private Stays sound; // on the phone that stays
    private Ears ears;   // on the walking phone, while syncing

    volatile boolean linked, ready;
    volatile double metres = Double.NaN;
    private volatile long measuredAt;
    private volatile double magnetic = Double.NaN, loud = Double.NaN;
    volatile String trouble = "";
    private volatile String using = "-";

    static Pairing begin(Context context, boolean stays) {
        end();
        current = new Pairing(context.getApplicationContext(), stays);
        current.start();
        return current;
    }

    static void end() {
        if (current != null) current.stop();
        current = null;
    }

    private Pairing(Context context, boolean stays) {
        this.context = context;
        this.stays = stays;
        link = new Link(context, stays, new Link.Listener() {
            @Override public void line(String line) { heard(line); }
            @Override public void connected(boolean is) {
                linked = is;
                if (is) {
                    trouble = "";
                    if (!stays) {
                        link.send("c " + using);
                        if (ready) link.send("ok " + Math.round(metres * 100));
                    }
                }
                if (stays) {
                    // until it is told otherwise, the chirp both phones sync on: one that can be heard
                    if (sound != null) sound.listenFor(is ? Chirp.audibleLow() : null);
                }
            }
            @Override public void trouble(String what) { trouble = what; }
        });
    }

    private void start() {
        if (stays) {
            sound = new Stays(context, new Stays.Listener() {
                @Override public void heard(double before) { link.send("d " + Math.round(before * 10)); }
                @Override public void readings(double m, double s) {
                    if (!Double.isNaN(m)) link.send(String.format(Locale.US, "q %.1f %.0f", m, s));
                }
                @Override public void trouble(String what) { handler.post(() -> trouble = what); }
            });
            sound.start();
        }
        link.start();
        if (!stays) sync();
    }

    /** The walking phone chirps out loud until both have heard each other. */
    private void sync() {
        using = Chirp.audibleLow().name;
        ears = new Ears(context, Chirp.audibleLow(), new Ears.Listener() {
            @Override public void ping(long ms, double quiet, double high, byte[] profile) { }
            @Override public void deaf(boolean is) { }
            @Override public void other(long ms, double after) { apart(after, ms); }
        });
        ears.answer(Ranging.answer(Chirp.audibleLow()));
        ears.start();
        handler.post(again);
    }

    private final Runnable again = new Runnable() {
        @Override public void run() {
            if (current != Pairing.this) return;
            if (linked) link.send("c " + using); // in case one went missing
            handler.postDelayed(this, 3000);
        }
    };

    /** The walking phone's half of a measurement, from whichever ears are listening. Gives the distance when it counts. */
    synchronized double apart(double after, long ms) {
        return counted(meter.mine(after, SystemClock.elapsedRealtime()));
    }

    private Listener walker;
    /** The walk, which wants each distance and reading as it comes. */
    interface Listener { void apart(double metres); void stayed(double magnetic, double sound); }
    void tell(Listener to) { walker = to; }

    private synchronized double counted(double d) {
        if (Double.isNaN(d)) return d;
        metres = d;
        measuredAt = SystemClock.elapsedRealtime();
        if (walker != null) walker.apart(d);
        if (!ready) {
            ready = true;
            handler.post(() -> { quiet(); link.send("ok " + Math.round(d * 100)); });
        }
        return d;
    }

    private void heard(String line) {
        String[] p = line.split(" ", 2);
        if (p.length < 2) return;
        try {
            if (stays) {
                if (p[0].equals("c") && sound != null) sound.listenFor(p[1].equals("-") ? null : Tuning.named(p[1]));
                if (p[0].equals("ok")) { ready = true; metres = Integer.parseInt(p[1]) / 100.0; measuredAt = SystemClock.elapsedRealtime(); }
                return;
            }
            if (p[0].equals("d")) synchronized (this) { counted(meter.theirs(Integer.parseInt(p[1]) / 10.0, SystemClock.elapsedRealtime())); }
            if (p[0].equals("q")) {
                String[] v = p[1].split(" ");
                magnetic = Double.parseDouble(v[0]);
                loud = Double.parseDouble(v[1]);
                if (walker != null) walker.stayed(magnetic, loud);
            }
        } catch (IllegalArgumentException | ArrayIndexOutOfBoundsException ignored) { } // a garbled line
    }

    private final Object lock = new Object();

    private Ears take() {
        synchronized (lock) {
            Ears e = ears;
            ears = null;
            return e;
        }
    }

    /** Ends the syncing chirps; the link stays. */
    private void quiet() {
        Ears e = take();
        if (e == null) return;
        using = "-";
        link.send("c -");
        new Thread(e::stop).start(); // stopping waits for its thread
    }

    /** The same, but gone by the time it returns, so a walk can have the speaker and set the volume after. */
    void hush() {
        Ears e = take();
        if (e == null) return;
        using = "-";
        link.send("c -");
        e.stop();
    }

    /** Which chirp the walk is using now, or null while it isn't chirping. */
    void use(Chirp c) {
        handler.post(() -> {
            quiet(); // the walk has the microphone now
            using = c == null ? "-" : c.name;
            link.send("c " + using);
        });
    }

    /** For the list on screen while walking. */
    String say() {
        if (stays) return "";
        if (!linked) return "not linked";
        return SystemClock.elapsedRealtime() - measuredAt > 6000 ? "out of earshot" : String.format(Locale.US, "%.0f ft away", metres * 3.281);
    }

    private void stop() {
        handler.removeCallbacksAndMessages(null);
        quiet();
        link.close();
        if (sound != null) { Stays s = sound; sound = null; new Thread(s::stop).start(); }
        walker = null;
    }
}
