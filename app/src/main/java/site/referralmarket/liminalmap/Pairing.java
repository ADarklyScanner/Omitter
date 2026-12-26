package site.referralmarket.liminalmap;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * The two-phone link, which outlives its screen so that walking can use it. One phone walks, one stays put.
 *
 * Between them: "c name" the chirp the walker is using ("c -" for none), "ok cm" it has the distance, from the
 * walker; "d n" samples from the walker's chirp to its own, "q magnetic sound" its readings, from the other.
 */
public final class Pairing {
    public static Pairing current;

    final boolean stays;
    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Link link;
    private final Ranging.Meter meter = new Ranging.Meter();
    private Stays sound; // on the phone that stays
    private Ears ears;   // on the walking phone, while syncing
    private WifiRange wifi;
    private final Rough rough = new Rough();
    private long linkedSince, wifiSaid;
    private final Exchange exchange;
    private int psm; // the number the phone that stays can be called on for a swap
    private static final long SWAP_AGAIN = 180_000;
    /** Ready without ever having heard a chirp. */
    volatile boolean wifiOnly;
    private static final long CHIRPS_FIRST = 30000; // Wi-Fi only gets to say "ready" once chirps have had this long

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
        exchange = new Exchange(context);
        link = new Link(context, stays, new Link.Listener() {
            @Override public void line(String line) { heard(line); }
            @Override public void connected(boolean is) {
                linked = is;
                if (is) {
                    linkedSince = SystemClock.elapsedRealtime();
                    trouble = "";
                    if (!stays) {
                        link.send("c " + using);
                        if (ready) link.send("ok " + Math.round(metres * 100));
                    }
                    introduce();
                    handler.postDelayed(Pairing.this::introduce, 4000); // the first can be lost while the link settles
                    handler.postDelayed(Pairing.this::offer, 5000);
                }
                if (!is) handler.removeCallbacks(Pairing.this::offer);
                if (is) {
                }
                if (stays) {
                    // until it is told otherwise, the chirp both phones sync on: one that can be heard
                    if (sound != null) sound.listenFor(is ? Chirp.audibleLow() : null);
                }
            }
            @Override public void trouble(String what) { trouble = what; }
        });
    }

    /** Starts, or keeps up, the swapping of recordings: straight after linking and now and then after. */
    private void offer() {
        if (current != this || !linked || !Exchange.on(context)) return;
        if (stays) {
            int number = exchange.listen();
            if (number > 0) link.send("p " + number);
        } else if (Session.current == null || !Session.current.walking) { // a walk needs the link to itself
            exchange.call(link.peer(), psm);
        }
    }

    private final Runnable offerNowAndThen = new Runnable() {
        @Override public void run() {
            offer();
            handler.postDelayed(this, SWAP_AGAIN);
        }
    };

    void swapping(boolean on) {
        Exchange.set(context, on);
        if (on) handler.post(this::offer);
    }

    String swapSays() { return exchange.say(); }

    private void start() {
        handler.postDelayed(offerNowAndThen, SWAP_AGAIN);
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
        wifi = new WifiRange(context, stays, this::byWifi);
        wifi.start();
        if (!stays) sync();
    }

    /** The walking phone's distance by Wi-Fi. */
    private synchronized void byWifi(double raw) {
        long now = SystemClock.elapsedRealtime();
        double d = rough.wifi(raw, now);
        wifiSaid++;
        if (walker != null) walker.roughly(d);
        if (!ready && linked && wifiSaid >= 3 && now - linkedSince > CHIRPS_FIRST) {
            ready = wifiOnly = true;
            double said = rough.now(now);
            handler.post(() -> { quiet(); link.send("ok " + Math.round(said * 100)); });
        }
    }

    /** How far apart the phones are now: by chirps if they can, else by Wi-Fi, else the last chirp; NaN if never. */
    synchronized double distance() {
        long now = SystemClock.elapsedRealtime();
        if (now - measuredAt <= 6000 && !Double.isNaN(metres)) return metres;
        double w = rough.now(now);
        return Double.isNaN(w) ? metres : w;
    }

    /** For the end of the map file. */
    String wifiAbout() { return wifi == null ? "off" : wifi.about() + String.format(Locale.US, ", reads %.2f m over", rough.bias()); }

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
    interface Listener { void apart(double metres); void roughly(double metres); void stayed(double magnetic, double sound); }
    void tell(Listener to) { walker = to; }

    /** Two Galaxy phones 1.5 ft apart read about 0.1 m long, so that much comes off. */
    private static final double READS_LONG = 0.1;
    private long heardAt = -100000;

    private synchronized double counted(double measured) {
        if (Double.isNaN(measured)) return measured;
        double d = Math.max(0, measured - READS_LONG);
        heardAt = SystemClock.elapsedRealtime();
        metres = d;
        measuredAt = SystemClock.elapsedRealtime();
        rough.chirp(d, measuredAt);
        wifiOnly = false;
        if (walker != null) walker.apart(d);
        if (!ready) {
            ready = true;
            handler.post(() -> { quiet(); link.send("ok " + Math.round(d * 100)); });
        }
        return d;
    }

    /** Tells the other phone what this one is called, so its lists can say which signals are yours. */
    @SuppressLint("MissingPermission")
    private void introduce() {
        if (!linked || current != this || !Phone.granted(context, Manifest.permission.BLUETOOTH_CONNECT)) return;
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        String name = adapter == null ? null : adapter.getName();
        if (name != null && !name.isEmpty()) link.send("n " + cut(name));
    }

    private static String cut(String name) { return name.length() > Tags.SENT ? name.substring(0, Tags.SENT) : name; }

    /** This phone has just started a hotspot of its own. */
    public void hotspot(String name) {
        if (linked && name != null && !name.isEmpty()) handler.post(() -> link.send("h " + cut(name)));
    }

    /** Whoever is running the two phones' turns at testing each other. */
    volatile Consumer<String> turns;

    void sendLine(String line) { link.send(line); }

    private void heard(String line) {
        String[] p = line.split(" ", 2);
        if (p.length < 2) return;
        if (p[0].equals("T") || p[0].equals("H") || p[0].equals("R") || p[0].equals("C") || p[0].equals("X")) {
            Consumer<String> to = turns;
            if (to != null) handler.post(() -> to.accept(line));
            return;
        }
        if (p[0].equals("p") && !stays) {
            try { psm = Integer.parseInt(p[1]); } catch (NumberFormatException e) { return; }
            handler.post(this::offer);
            return;
        }
        if (p[0].equals("n") || p[0].equals("h")) {
            Tags.other(context, p[0].equals("n") ? "name" : "hotspot", p[1]);
            return;
        }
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
        long now = SystemClock.elapsedRealtime();
        if (linked && now - measuredAt <= 6000) return Ranging.feet(metres) + " away";
        double w;
        synchronized (this) { w = rough.now(now); }
        if (!Double.isNaN(w)) return String.format(Locale.US, "about %.0f ft away by Wi-Fi", w * 3.281);
        if (linked && now - heardAt <= 60_000) return Ranging.feet(metres) + ", last heard " + (now - heardAt) / 1000 + " s ago";
        return linked ? "out of earshot" : "not linked";
    }

    private void stop() {
        handler.removeCallbacksAndMessages(null);
        quiet();
        if (wifi != null) wifi.close();
        exchange.close();
        link.close();
        if (sound != null) { Stays s = sound; sound = null; new Thread(s::stop).start(); }
        walker = null;
    }
}
