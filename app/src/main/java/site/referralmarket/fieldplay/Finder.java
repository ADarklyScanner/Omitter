package site.referralmarket.fieldplay;

import android.os.Handler;
import android.os.Looper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/**
 * Re-runs suspects against blank trials, in random order, to see which one really causes a change.
 * Then drops outputs that are not needed and tries different settings.
 */
final class Finder {
    static final int MANUAL = -1; // changes only the person can see or hear
    private static final int TRIALS = 6, QUIET_MS = 4000, LIVE_MS = 6000, MANUAL_LIVE_MS = 10000, GRACE_MS = 1500;

    private final Engine engine;
    private final Watcher watcher;
    private final Consumer<String> status, done, note;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final StringBuilder report = new StringBuilder();
    private int signal;
    private Config cause;
    private boolean running, hit, linked, quick;
    private String verdict = "", step = "";
    private float progress;

    Finder(Engine engine, Watcher watcher, Consumer<String> status, Consumer<String> done, Consumer<String> note) {
        this.engine = engine;
        this.watcher = watcher;
        this.status = status;
        this.done = done;
        this.note = note;
    }

    boolean running() { return running; }

    /** True when the last search passed twice. */
    boolean linked() { return linked; }

    /** The last search in one line, with its counts. */
    String verdict() { return verdict; }

    /** The smallest combination confirmed by the last search. */
    Config cause() { return cause.copy(); }

    boolean manual() { return running && signal == MANUAL; }

    void changed(int which) { if (which == signal) hit = true; }

    /** Which trial is under way, for the record. */
    String step() { return step; }

    /** How much of this round is done, 0 to 1. */
    float progress() { return progress; }

    /** quick answers only whether the outputs did it, without looking for the smallest cause. */
    void start(int which, Config suspect, boolean quick) {
        cancel();
        this.quick = quick;
        running = true;
        signal = which;
        cause = suspect.copy();
        linked = false;
        verdict = "";
        report.setLength(0);
        report.append("Looking for: ").append((which == MANUAL ? "what you noticed" : watcher.signals.get(which).name)).append('\n');
        compare("Everything", cause, (with, blank) -> {
            if (!Rules.convincing(with, blank)) {
                verdict = Rules.result(with, blank, -1, -1, TRIALS);
                finish(verdict);
                return;
            }
            compare("Everything, second pass", cause, (again, quiet) -> {
                verdict = Rules.result(with, blank, again, quiet, TRIALS);
                linked = Rules.convincing(again, quiet);
                if (linked && !quick) trim(0); else finish(verdict);
            });
        });
    }

    void cancel() {
        running = false;
        handler.removeCallbacksAndMessages(null);
    }

    /** Try removing each output; keep it out if the change still happens. */
    private void trim(int mode) {
        if (mode == Config.NAMES.length) { vary(0); return; }
        if (!cause.has(mode) || cause.mask == (1 << mode)) { trim(mode + 1); return; }
        Config without = cause.copy();
        without.mask &= ~(1 << mode);
        compare("Without " + Config.NAMES[mode], without, (with, blank) -> {
            if (Rules.convincing(with, blank)) cause = without;
            trim(mode + 1);
        });
    }

    private void vary(int step) {
        boolean sound = cause.has(Config.SPEAKER) || cause.has(Config.COIL);
        Config v = cause.copy();
        String label;
        switch (step) {
            case 0: label = "Half the pitch"; v.hz = Math.max(20, v.hz / 2); v.rightHz = Math.max(20, v.rightHz / 2); break;
            case 1: label = "Double the pitch"; v.hz = Math.min(20000, v.hz * 2); v.rightHz = Math.min(20000, v.rightHz * 2); break;
            case 2: label = "Half the strength"; v.strength = Math.max(1, v.strength / 2); break;
            case 3: label = "Half the on time"; v.onMs = Math.max(20, v.onMs / 2); break;
            case 4: label = "Double the on time"; v.onMs = Math.min(2000, v.onMs * 2); break;
            default: finish(verdict + "\nSmallest set that did it: " + cause.describe()); return;
        }
        if (step < 2 && !sound) { vary(step + 1); return; }
        compare(label, v, (with, blank) -> vary(step + 1));
    }

    private interface Result { void of(int with, int blank); }

    private void compare(String label, Config config, Result result) {
        List<Boolean> order = new ArrayList<>();
        for (int i = 0; i < TRIALS; i++) { order.add(true); order.add(false); }
        Collections.shuffle(order);
        trial(label, config, order, 0, new int[2], result);
    }

    private void trial(String label, Config config, List<Boolean> order, int index, int[] hits, Result result) {
        if (!running) return;
        if (index == order.size()) {
            report.append('\n').append(label).append(": ").append(hits[0]).append('/').append(TRIALS)
                    .append(" with it, ").append(hits[1]).append('/').append(TRIALS).append(" without")
                    .append("\n  ").append(config.describe()).append('\n');
            result.of(hits[0], hits[1]);
            return;
        }
        boolean live = order.get(index);
        String name = label + ", trial " + (index + 1) + " of " + order.size();
        String which = name + (live ? ", with it" : ", without");
        step = "before " + name;
        progress = index / (float) order.size();
        int each = QUIET_MS + (signal == MANUAL ? MANUAL_LIVE_MS + GRACE_MS : LIVE_MS);
        status.accept(name + ", " + left((order.size() - index) * each / 1000) + " left in this round\n"
                + (signal == MANUAL ? "Tap It happened when you notice it"
                : "Keep the phone still. Running now: " + (live ? config.names() : "nothing")));
        engine.stop();
        handler.postDelayed(() -> {
            hit = false;
            step = which;
            if (live) engine.apply(config);
            handler.postDelayed(() -> {
                engine.stop();
                // a late reaction still counts
                handler.postDelayed(() -> {
                    if (hit) hits[live ? 0 : 1]++;
                    note.accept(which + ": " + (hit ? "changed" : "no change"));
                    trial(label, config, order, index + 1, hits, result);
                }, signal == MANUAL ? GRACE_MS : 0);
            }, signal == MANUAL ? MANUAL_LIVE_MS : LIVE_MS);
        }, QUIET_MS);
    }

    static String left(int seconds) { return seconds < 60 ? seconds + " s" : (seconds + 30) / 60 + " min"; }

    private void finish(String conclusion) {
        running = false;
        engine.stop();
        done.accept(conclusion + "\n\n" + report);
    }
}
