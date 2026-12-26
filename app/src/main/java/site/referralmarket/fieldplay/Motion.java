package site.referralmarket.fieldplay;

/**
 * What the phone is doing: still, walking, riding, or covered up in a pocket. Told from GPS speed, the beat of
 * steps and the sensor by the earpiece. No Android in it, so every build checks it.
 */
final class Motion {
    static final String STILL = "still", WALKING = "walking", RIDING = "riding";
    private static final float BRISK = 3, FAST = 6, STOPPED = 0.8f; // metres a second; walking is about 1.4
    private static final long STOP_MS = 8000, RIDE_OVER_MS = 180_000, NO_FIX_MS = 120_000;
    private static final long STEP_MIN_MS = 250, STEP_MAX_MS = 1200, WALK_OVER_MS = 2500, STIR_MS = 30_000;
    private static final int STEPS = 6;
    private static final long NEVER = -1_000_000_000L;

    private boolean moving, low = true, near;
    private long rodeAt, slowSince, fixAt, stepAt, walkedAt, stirredAt, nearAt;
    private int brisk, steps;

    Motion() { reset(); }

    void reset() {
        moving = near = false;
        low = true;
        rodeAt = stepAt = walkedAt = stirredAt = nearAt = slowSince = fixAt = NEVER;
        brisk = steps = 0;
    }

    /** A GPS fix: speed, and how far off the place may be in metres (0 when not said). */
    void speed(long ms, float speed, float off) {
        if (off > 50) return; // a poor fix, as indoors, can claim any speed at all
        fixAt = ms;
        // running also beats like steps, so only a vehicle's speed overrides them
        brisk = speed >= BRISK && (speed >= FAST || !walking(ms)) ? brisk + 1 : 0;
        if (brisk >= 3) moving = true;
        if (speed >= STOPPED) {
            slowSince = NEVER;
            if (moving) rodeAt = ms;
        } else {
            if (slowSince == NEVER) slowSince = ms;
            if (ms - slowSince >= STOP_MS) moving = false;
        }
    }

    /** The whole pull on the accelerometer, gravity and all. buzzing: the phone's own motor is running. */
    void pull(long ms, float pull, boolean buzzing) {
        if (buzzing) { steps = 0; low = true; return; }
        if (pull < 9.9f) { low = true; return; }
        if (!low || pull < 11.2f) return;
        low = false;
        long gap = ms - stepAt;
        if (gap < STEP_MIN_MS) return;
        steps = gap <= STEP_MAX_MS ? steps + 1 : 1;
        stepAt = ms;
        if (steps >= STEPS) walkedAt = stirredAt = ms;
    }

    void turned(long ms) { stirredAt = ms; }

    void cover(long ms, boolean close) {
        if (near || close) nearAt = ms;
        near = close;
    }

    boolean walking(long ms) { return ms - walkedAt < WALK_OVER_MS; }

    /** Going along in a vehicle this moment. A stop at a light, or in a parking lot, is not. */
    boolean going(long ms) { return moving && ms - fixAt < NO_FIX_MS; }

    /** In a vehicle, moving or waiting: what is usual there is not what is usual at a table. */
    boolean riding(long ms) { return going(ms) || ms - rodeAt < RIDE_OVER_MS && walkedAt < rodeAt; }

    /** Too much going on for a test to mean anything. */
    boolean busy(long ms) { return going(ms) || walking(ms); }

    String kind(long ms) { return riding(ms) ? RIDING : walking(ms) ? WALKING : STILL; }

    /** Something is over the top of the screen. */
    boolean covered() { return near; }

    /** Covered and carried: a pocket or a bag, where a squeeze reads as air pressure. */
    boolean pocketed(long ms) { return (near || ms - nearAt < 5000) && ms - stirredAt < STIR_MS; }
}
