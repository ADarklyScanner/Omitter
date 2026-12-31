package site.referralmarket.fieldplay;

import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Handler;
import android.os.SystemClock;

import java.util.function.Function;

/** Beeps faster as the chosen device gets stronger. */
final class Seeker {
    /** closeness runs from 0, far, to 1, right beside it. */
    interface Say { void say(String words, double closeness); }

    private final Handler handler;
    private final Function<Watcher.Device, String> called;
    private final Say out;
    private Watcher.Device seeking;
    private ToneGenerator beeper;
    private double smooth, then;
    private long heard, compared;
    private String trend = "";

    Seeker(Handler handler, Function<Watcher.Device, String> called, Say out) {
        this.handler = handler;
        this.called = called;
        this.out = out;
    }

    /** False when there will be no beeping, only the screen. */
    boolean start(Watcher.Device device) {
        stop();
        seeking = device;
        smooth = then = device.strength;
        heard = device.lastSeen;
        compared = SystemClock.elapsedRealtime();
        trend = "";
        try {
            beeper = new ToneGenerator(AudioManager.STREAM_MUSIC, 80);
        } catch (RuntimeException ignored) { } // said by the caller
        tick.run();
        return beeper != null;
    }

    void stop() {
        handler.removeCallbacks(tick);
        seeking = null;
        if (beeper != null) { beeper.release(); beeper = null; }
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (seeking == null) return;
            long now = SystemClock.elapsedRealtime();
            if (seeking.lastSeen != heard) {
                heard = seeking.lastSeen;
                smooth += (seeking.strength - smooth) * 0.35;
            }
            if (now - compared > 3000) {
                double change = smooth - then;
                trend = change > 3 ? ", warmer" : change < -3 ? ", colder" : ", about the same";
                then = smooth;
                compared = now;
            }
            String name = called.apply(seeking);
            if (name.isEmpty()) name = "Unnamed " + seeking.address;
            boolean quiet = now - seeking.lastSeen > (seeking.kind.equals("Wi-Fi") ? 40000 : 8000);
            double closeness = Math.max(0, Math.min(1, (smooth + 95) / 55));
            out.say(name + "\n" + (quiet ? "Lost it, go back a little" : Math.round(smooth) + " dBm" + trend), quiet ? 0 : closeness);
            if (!quiet && beeper != null) beeper.startTone(ToneGenerator.TONE_PROP_BEEP, 60);
            handler.postDelayed(this, quiet ? 1000 : Math.round(1500 - 1350 * closeness));
        }
    };
}
