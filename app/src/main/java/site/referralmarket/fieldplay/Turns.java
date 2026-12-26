package site.referralmarket.fieldplay;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;

/**
 * Two linked phones taking turns: one pulses an output while the other watches its readings for the same beat,
 * then they change places. With the hotspot, the watcher counts how often it hears the other one's come up.
 *
 * Between them, over the link: "T k" start turn k, "H name" the hotspot just started, "R k reading" something
 * that kept time, "C k caught tries" hotspot catches, "X" stop. The walking phone leads.
 */
public final class Turns {
    private static final int[] OUTPUTS = {Config.SPEAKER, Config.VIBRATE, Config.TORCH, Config.HOTSPOT};
    private static final int STEPS = OUTPUTS.length * 2;
    private static final long LEAD_IN = 1500, PULSING = 38_000, TURN = 42_000, PERIOD = 2000;
    private static final long SPOT_ON = 9000, SPOT_OFF = 3000, SPOT_TRIES = 3;
    private static final int CUT = 15, LINE_GAP = 250;

    private final Activity activity;
    private final Consumer<String> link;
    private final boolean leads;
    private final DoubleSupplier apart;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<String> outbox = new ArrayDeque<>();
    private final Engine engine;
    private final Watcher watcher;
    private final Timeline timeline;
    private final Rhythm rhythm = new Rhythm(4000);
    /** For each output: what the other phone noticed of this one's, and this one of the other's. */
    private final Map<Integer, List<String>> theyNoticed = new LinkedHashMap<>(), weNoticed = new LinkedHashMap<>();
    /** Times either phone was picked up or turned partway through, which spoils that turn. */
    private final List<String> moved = new ArrayList<>();
    private boolean movedThisTurn;
    private boolean running, done;
    private int step = -1, caught, tries;
    private long started;
    private String hotspot = "";

    public Turns(Activity activity, boolean leads, Consumer<String> link, DoubleSupplier apart) {
        this.activity = activity;
        this.leads = leads;
        this.link = link;
        this.apart = apart;
        engine = new Engine(activity, (on, color, strength) -> { }, why -> { });
        engine.started = name -> say("H " + (name.length() > 17 ? name.substring(0, 17) : name));
        watcher = new Watcher(activity.getApplicationContext(), (signal, from, to) -> { });
        timeline = new Timeline(activity);
    }

    public boolean running() { return running; }

    public boolean done() { return done; }

    /** The walking phone's button. */
    public void start() {
        if (!leads || running) return;
        turn(0);
    }

    public void heard(String line) {
        String[] p = line.split(" ", 3);
        try {
            if (p[0].equals("T") && !leads) {
                int k = Integer.parseInt(p[1]);
                if (k == 0 || running) turn(k);
            } else if (p[0].equals("X")) {
                end(false);
            } else if (p[0].equals("H") && running) {
                hotspot = line.substring(2);
            } else if (p[0].equals("M") && running) {
                note("The other phone was moved during " + turnName(Integer.parseInt(p[1])));
            } else if (p[0].equals("R")) {
                String reading = full(p[2]);
                add(theyNoticed, Integer.parseInt(p[1]), reading);
                timeline.add(Timeline.INFO, 0, "The other phone noticed " + reading);
            } else if (p[0].equals("C")) {
                String[] c = p[2].split(" ");
                tally("theirs", Integer.parseInt(c[0]), Integer.parseInt(c[1]));
                add(theyNoticed, Integer.parseInt(p[1]), "heard the hotspot " + c[0] + " of " + c[1] + " times");
                timeline.add(Timeline.INFO, 0, "The other phone heard this one's hotspot " + c[0] + " of " + c[1] + " times");
            }
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException ignored) { } // a garbled line
    }

    private String full(String cut) {
        for (Watcher.Signal g : watcher.signals) if (g.name.startsWith(cut)) return g.name;
        return cut;
    }

    private static void add(Map<Integer, List<String>> map, int k, String what) {
        if (k < 0 || k >= STEPS) return;
        List<String> list = map.get(OUTPUTS[k / 2]);
        if (list == null) map.put(OUTPUTS[k / 2], list = new ArrayList<>());
        if (!list.contains(what)) list.add(what);
    }

    private void turn(int k) {
        if (!running) {
            running = true;
            done = false;
            theyNoticed.clear();
            weNoticed.clear();
            moved.clear();
            timeline.begin("Started watching. Taking turns with the other phone. This one is the " + Build.MODEL);
            watcher.start();
        }
        handler.removeCallbacks(next);
        handler.removeCallbacks(look);
        handler.removeCallbacks(still);
        engine.stop();
        if (k >= STEPS) {
            if (leads) say("T " + k);
            end(true);
            return;
        }
        step = k;
        started = SystemClock.elapsedRealtime();
        caught = tries = 0;
        hotspot = "";
        if (leads) say("T " + k);
        int output = OUTPUTS[k / 2];
        boolean pulses = (k % 2 == 0) == leads;
        movedThisTurn = false;
        timeline.add(Timeline.INFO, 0, "Turn " + (k + 1) + " of " + STEPS + ": " + turnName(k) + (pulses ? ", this one pulses" : ", this one watches"));
        handler.postDelayed(still, LEAD_IN);
        if (pulses) {
            if (able(output)) handler.postDelayed(() -> pulse(output, k), LEAD_IN);
            else add(theyNoticed, k, "(can't run here)");
            handler.postDelayed(() -> {
                if (step != k) return;
                if (output == Config.HOTSPOT && engine.hotspotFailed()) add(theyNoticed, k, "(the hotspot would not start)");
                engine.stop();
            }, LEAD_IN + PULSING);
        } else {
            rhythm.clear();
            handler.postDelayed(look, LEAD_IN);
            handler.postDelayed(() -> report(k), TURN - 1500);
        }
        if (leads) handler.postDelayed(next, TURN);
    }

    private final Runnable next = () -> turn(step + 1);

    private String turnName(int k) {
        if (k < 0 || k >= STEPS) return "a turn";
        boolean mine = (k % 2 == 0) == leads;
        return (mine ? "this phone's " : "the other phone's ") + Config.NAMES[OUTPUTS[k / 2]].toLowerCase(java.util.Locale.US) + " turn";
    }

    private void note(String what) {
        moved.add(what);
        timeline.add(Timeline.INFO, 0, what);
    }

    /** Twice a second: a phone that turns while it should be lying still has been picked up or knocked. */
    private final Runnable still = new Runnable() {
        @Override public void run() {
            if (!running) return;
            // its own buzzing would pass for being moved
            boolean buzzing = OUTPUTS[step / 2] == Config.VIBRATE && (step % 2 == 0) == leads;
            if (!movedThisTurn && !buzzing && watcher.turnedAt > started + LEAD_IN) {
                movedThisTurn = true;
                note("This phone was moved during " + turnName(step));
                say("M " + step);
            }
            handler.postDelayed(this, 500);
        }
    };

    private boolean able(int output) {
        if (output == Config.VIBRATE) return engine.hasVibrator();
        if (output == Config.TORCH) return activity.getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH);
        if (output == Config.HOTSPOT) return Compat.granted(activity, Build.VERSION.SDK_INT >= 33
                ? android.Manifest.permission.NEARBY_WIFI_DEVICES : android.Manifest.permission.ACCESS_FINE_LOCATION);
        return true;
    }

    private void pulse(int output, int k) {
        if (!running || step != k) return;
        Config c = new Config();
        c.mask = 1 << output;
        c.onMs = c.offMs = (int) PERIOD / 2;
        if (output == Config.HOTSPOT) { c.onMs = (int) SPOT_ON; c.offMs = (int) SPOT_OFF; }
        c.strength = 60;
        c.hz = c.rightHz = 1000;
        engine.apply(c);
    }

    /** Ten times a second while the other phone pulses. */
    private final Runnable look = new Runnable() {
        @Override public void run() {
            if (!running) return;
            long since = SystemClock.elapsedRealtime() - started - LEAD_IN;
            int output = OUTPUTS[step / 2];
            if (output == Config.HOTSPOT) {
                long cycle = since / (SPOT_ON + SPOT_OFF);
                if (cycle < SPOT_TRIES && cycle >= tries && !hotspot.isEmpty()) {
                    for (Watcher.Device d : watcher.found.values()) {
                        // the name is cut to fit the link, and it must have been heard since this try began
                        if (d.kind.equals("Wi-Fi") && d.name.startsWith(hotspot) && d.lastSeen - started - LEAD_IN >= cycle * (SPOT_ON + SPOT_OFF)) {
                            caught++;
                            tries = (int) cycle + 1;
                            break;
                        }
                    }
                }
            } else {
                for (int i = 0; i < watcher.signals.size(); i++) {
                    Watcher.Signal g = watcher.signals.get(i);
                    if (!g.seen || !g.off.isEmpty()) continue;
                    float value = i == Watcher.MOVE || i == Watcher.TURN ? g.swung() : g.value;
                    rhythm.add(g.name, g.unit, g.floor, "the other phone's " + Config.NAMES[output], PERIOD, since, value);
                }
            }
            if (since < PULSING) handler.postDelayed(this, 100);
        }
    };

    private void report(int k) {
        if (!running || step != k) return;
        handler.removeCallbacks(look);
        int output = OUTPUTS[k / 2];
        if (output == Config.HOTSPOT) {
            if (!watcher.signals.get(Watcher.WIFI).off.isEmpty()) {
                add(weNoticed, k, "Wi-Fi couldn't be listened to here");
                timeline.add(Timeline.INFO, 0, "Wi-Fi couldn't be listened to here");
                return;
            }
            if (hotspot.isEmpty()) { // it never started one
                timeline.add(Timeline.INFO, 0, "The other phone's hotspot never started");
                return;
            }
            int of = (int) SPOT_TRIES;
            tally("ours", caught, of);
            add(weNoticed, k, "heard the hotspot " + caught + " of " + of + " times");
            say("C " + k + " " + caught + " " + of);
            timeline.add(Timeline.INFO, 0, "Heard the other phone's hotspot " + caught + " of " + of + " times");
            return;
        }
        List<Rhythm.Found> all = rhythm.found();
        if (all.isEmpty()) timeline.add(Timeline.INFO, 0, "Nothing kept time with it");
        for (Rhythm.Found f : all) {
            add(weNoticed, k, f.reading);
            timeline.add(Timeline.INFO, 0, f.line());
            say("R " + k + " " + (f.reading.length() > CUT ? f.reading.substring(0, CUT) : f.reading));
        }
    }

    /** One line at a time: the link drops old ones when too many wait. */
    private void say(String line) {
        outbox.add(line);
        if (outbox.size() == 1) handler.post(send);
    }

    private final Runnable send = new Runnable() {
        @Override public void run() {
            String line = outbox.poll();
            if (line != null) link.accept(line);
            if (!outbox.isEmpty()) handler.postDelayed(this, LINE_GAP);
        }
    };

    /** Catches, kept from one day to the next, by who was listening and how far apart they were. */
    private void tally(String who, int caught, int of) {
        double m = apart.getAsDouble();
        String key = who + "|" + (Double.isNaN(m) ? "distance unknown" : m < 1 ? "within 3 ft" : m < 3 ? "3 to 10 ft" : "over 10 ft");
        SharedPreferences kept = activity.getSharedPreferences("caught", Context.MODE_PRIVATE);
        String[] was = kept.getString(key, "0/0").split("/");
        kept.edit().putString(key, (Integer.parseInt(was[0]) + caught) + "/" + (Integer.parseInt(was[1]) + of)).apply();
    }

    /** How often each phone has caught the other's hotspot, one line per way and distance; "" before any try. */
    static String catches(Context c) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, ?> e : new java.util.TreeMap<>(c.getSharedPreferences("caught", Context.MODE_PRIVATE).getAll()).entrySet()) {
            String[] k = e.getKey().split("\\|"), v = String.valueOf(e.getValue()).split("/");
            if (k.length < 2 || v.length < 2) continue;
            b.append(k[0].equals("ours") ? "This phone heard the other's, " : "The other phone heard this one's, ")
                    .append(k[1]).append(": ").append(v[0]).append(" of ").append(v[1]).append('\n');
        }
        return b.toString().trim();
    }

    /** Where it has got to, or what came of it. */
    public String say() {
        if (running) {
            if (step < 0) return "";
            int output = OUTPUTS[step / 2];
            boolean pulses = (step % 2 == 0) == leads;
            long left = ((STEPS - step) * TURN - (SystemClock.elapsedRealtime() - started)) / 1000;
            return (pulses ? "This phone's " : "The other phone's ") + Config.NAMES[output].toLowerCase(java.util.Locale.US)
                    + ", " + (pulses ? "the other one watches" : "this one watches") + "\nAbout " + Finder.left((int) Math.max(0, left)) + " left. Leave both still.";
        }
        if (!done) return "";
        StringBuilder b = new StringBuilder();
        for (int output : OUTPUTS) {
            List<String> they = theyNoticed.get(output), we = weNoticed.get(output);
            b.append(Config.NAMES[output]).append("\n  From this phone: ").append(they == null ? "nothing noticed" : String.join(", ", they))
                    .append("\n  From the other: ").append(we == null ? "nothing noticed" : String.join(", ", we)).append('\n');
        }
        for (String one : moved) b.append(one).append('\n');
        String table = catches(activity);
        if (!table.isEmpty()) b.append("\nHotspot catches so far\n").append(table);
        return b.toString().trim();
    }

    /** Stopped by the person, here. */
    public void stop() {
        if (!running) return;
        say("X x");
        end(false);
    }

    private void end(boolean whole) {
        if (!running) return;
        running = false;
        done = whole;
        handler.removeCallbacks(next);
        handler.removeCallbacks(look);
        handler.removeCallbacks(still);
        engine.stop();
        if (!whole) timeline.add(Timeline.INFO, 0, "Stopped partway through");
        // the last results are still on their way, so the watcher stops now and the screen fills in as they land
        watcher.stop();
        timeline.end();
    }

    /** The screen is going. */
    public void close() {
        stop();
        while (!outbox.isEmpty()) link.accept(outbox.poll());
        handler.removeCallbacksAndMessages(null);
    }
}
