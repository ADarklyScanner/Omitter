package site.referralmarket.fieldplay;

import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Steps through pitches and timings with the chosen outputs and notes which signals reacted. It also runs the
 * phone's check of itself: each output alone, to learn which of the phone's own readings it moves.
 */
final class Sweep {
    private static final int QUIET_MS = 4000, LIVE_MS = 5000, CHECK_MS = 36_000;
    private static final long CHECK_BLOCK_MS = 4000;
    private static final int[] CHECKED = {Config.SPEAKER, Config.COIL, Config.VIBRATE, Config.TORCH, Config.SCREEN, Config.HOTSPOT};
    private static final double[] PITCHES = {20, 60, 200, 600, 2000, 6000, 12000, 18000};
    private static final int[] TIMES = {100, 500, 1500};

    private final Engine engine;
    private final Watcher watcher;
    private final Consumer<String> status, done;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Set<Integer> reacted = new LinkedHashSet<>();
    private final StringBuilder report = new StringBuilder();
    private final List<Config> steps = new ArrayList<>(); // mask 0 is a blank step
    private boolean running, listening, checking;
    private float progress;
    private final Rhythm beat = new Rhythm(CHECK_BLOCK_MS);
    private Consumer<Map<Integer, Set<String>>> learned;
    private final Map<Integer, Set<String>> moves = new LinkedHashMap<>(); // output, then what it moved

    Sweep(Engine engine, Watcher watcher, Consumer<String> status, Consumer<String> done) {
        this.engine = engine;
        this.watcher = watcher;
        this.status = status;
        this.done = done;
    }

    boolean running() { return running; }

    /** 0 to 1. */
    float progress() { return progress; }

    void changed(int signal) { if (listening && signal >= 0) reacted.add(signal); }

    boolean checking() { return running && checking; }

    /** While checking: one look at one reading. */
    void sample(Watcher.Signal g, long period, long since, float value) {
        if (listening && checking) beat.add(g.name, g.unit, g.floor, "it", period, since, value);
    }

    /** able: which outputs can run now. learned gets, for each output tried, the readings it moves. */
    void check(java.util.function.IntPredicate able, Consumer<Map<Integer, Set<String>>> learned) {
        cancel();
        this.learned = learned;
        running = checking = true;
        report.setLength(0);
        moves.clear();
        steps.clear();
        for (int mode : CHECKED) {
            if (!able.test(mode)) continue;
            Config c = new Config();
            c.mask = 1 << mode;
            c.onMs = c.offMs = mode == Config.HOTSPOT ? 3000 : 500;
            c.strength = 60;
            c.hz = c.rightHz = 1000;
            steps.add(c);
        }
        engine.stop();
        step(0);
    }

    void start(Config base) {
        cancel();
        running = true;
        checking = false;
        report.setLength(0);
        steps.clear();
        boolean sound = base.has(Config.SPEAKER) || base.has(Config.COIL);
        for (double pitch : sound ? PITCHES : new double[]{base.hz}) {
            for (int time : TIMES) {
                Config c = base.copy();
                c.hz = pitch;
                c.rightHz = Math.min(20000, pitch * 1.5);
                c.onMs = time;
                c.offMs = time;
                steps.add(c);
                if (steps.size() % 4 == 3) steps.add(new Config());
            }
        }
        engine.stop();
        step(0);
    }

    void cancel() {
        running = false;
        listening = false;
        handler.removeCallbacksAndMessages(null);
    }

    private void step(int i) {
        if (i == steps.size() && checking) {
            running = false;
            learned.accept(moves);
            return;
        }
        if (i == steps.size()) {
            running = false;
            done.accept(report.length() == 0 ? "Nothing reacted at any setting."
                    : "Worth testing. Anything that also reacts with nothing running is just noise.\n\n" + report);
            return;
        }
        Config c = steps.get(i);
        progress = i / (float) steps.size();
        int live = checking ? CHECK_MS : LIVE_MS;
        status.accept((checking ? "Checking this phone, " + c.names() : "Sweep, step " + (i + 1) + " of " + steps.size()) + ", "
                + Finder.left((steps.size() - i) * (QUIET_MS + live) / 1000) + " left\nKeep the phone still");
        handler.postDelayed(() -> {
            reacted.clear();
            beat.clear();
            listening = true;
            if (c.mask != 0) engine.apply(c);
            handler.postDelayed(() -> {
                listening = false;
                engine.stop();
                if (checking) {
                    Set<String> moved = new LinkedHashSet<>();
                    for (Rhythm.Found f : beat.found()) moved.add(f.reading);
                    moves.put(Integer.numberOfTrailingZeros(c.mask), moved);
                } else if (!reacted.isEmpty()) {
                    List<String> names = new ArrayList<>();
                    for (int s : reacted) {
                        String name = watcher.signals.get(s).name;
                        names.add(name + (Rules.self(name, c.mask) ? " (probably the phone itself)" : ""));
                    }
                    report.append(c.mask == 0 ? "Nothing running" : c.describe())
                            .append("\n  ").append(String.join(", ", names)).append("\n\n");
                }
                step(i + 1);
            }, live);
        }, QUIET_MS);
    }
}
