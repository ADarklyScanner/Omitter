package site.referralmarket.liminalmap;

/**
 * Which floor the phone is on, going by air pressure turned into height. Weather, doors and a squeeze of the phone move
 * the pressure too, by several floors at worst, so a change counts only when it is climbed on foot, or when a lift was
 * felt setting off the same way.
 */
final class Storey {
    private static final double CLIMB = 1.2, ARM = 2.5; // metres
    private static final double PUSH = 0.25; // m/s2 for a second or so, which a lift gives and an arm or a step doesn't
    private static final long RIDE = 30000;
    private double height, base = Double.NaN, slow, floor;
    private long at, stillSince;
    private boolean climbing, lifted;
    private double quick, quicker, usual;
    private long feltAt, upAt = -RIDE, downAt = -RIDE;

    /** Takes the acceleration upward, with gravity taken off, many times a second. */
    void push(long ms, double up) {
        double dt = feltAt == 0 ? 0 : Math.max(0, Math.min(0.1, (ms - feltAt) / 1000.0));
        if (feltAt == 0) quick = quicker = usual = up;
        feltAt = ms;
        quicker += (up - quicker) * dt / 0.5; // twice over, so the bounce of walking all but cancels
        quick += (quicker - quick) * dt / 0.5;
        usual += (up - usual) * dt / 20; // what this phone reads when nothing pushes it
        if (quick - usual > PUSH) upAt = ms;
        else if (usual - quick > PUSH) downAt = ms;
    }

    /** True once a lift has been ridden. */
    boolean lifted() { return lifted; }

    /**
     * h is the height the pressure says. walked: a few steps have been taken. afoot: one was taken just now.
     * Gives back the metres above where the walk started.
     */
    double add(long ms, double h, boolean walked, boolean afoot) {
        double dt = at == 0 ? 0 : Math.min(1, (ms - at) / 1000.0);
        at = ms;
        if (Double.isNaN(base)) { base = height = slow = h; return floor; }
        height += (h - height) * dt / 1.5;
        slow += (height - slow) * dt / 3;
        // until a few steps are taken, a rise is the phone being picked up, not a floor
        if (!walked) { base = height - floor; slow = height; climbing = false; return floor; }
        double off = height - base - floor;
        if (!climbing) {
            boolean felt = ms - (off < 0 ? downAt : upAt) < RIDE;
            if (Math.abs(off) > ARM && felt || Math.abs(off) > CLIMB && afoot) { climbing = true; stillSince = ms; }
            else base += off * dt / 15;
        } else {
            floor += off;
            if (!afoot && ms - Math.max(upAt, downAt) < RIDE) lifted = true;
            if (Math.abs(height - slow) > 0.25) stillSince = ms;
            if (ms - stillSince > 4000) climbing = false;
        }
        return floor;
    }
}
