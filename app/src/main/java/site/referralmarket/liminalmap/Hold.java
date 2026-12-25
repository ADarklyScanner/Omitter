package site.referralmarket.liminalmap;

/**
 * How the phone is held. The charging end should be about level, because walls answer the chirps best head on.
 * With the camera it should also be rolled partly onto its side, so the camera sees where walls meet the floor.
 * A pose is where the charging end points and then where the camera side faces, z up.
 */
final class Hold {
    static final double ROLL = Math.PI / 4;
    private static final double LOW = -15, HIGH = 20, DOWN = -60, UP = -25, SLACK = 5;

    private Hold() { }

    private static double degrees(double up) { return Math.toDegrees(Math.asin(Math.max(-1, Math.min(1, up)))); }

    /** How far outside the good range, in degrees. 0 is good. */
    static double off(float[] pose, boolean camera) {
        double end = degrees(pose[2]), worst = Math.max(0, Math.max(LOW - end, end - HIGH));
        if (!camera) return worst;
        double looking = degrees(pose[5]);
        return Math.max(worst, Math.max(DOWN - looking, looking - UP));
    }

    /** Once green it takes a clear move to lose it, so it doesn't flicker. */
    static boolean good(float[] pose, boolean camera, boolean was) { return off(pose, camera) <= (was ? SLACK : 0); }

    /** The good pose nearest to this one, for someone facing hx, hy (length 1). */
    static float[] best(float[] pose, boolean camera, double hx, double hy) {
        double x, y, z;
        if (camera) {
            double side = pose[3] * hy - pose[4] * hx < 0 ? -1 : 1; // whichever way it already leans
            x = side * hy * Math.sin(ROLL);
            y = -side * hx * Math.sin(ROLL);
            z = -Math.cos(ROLL);
        } else { // without the camera the roll is up to them
            double along = pose[3] * hx + pose[4] * hy;
            x = pose[3] - along * hx;
            y = pose[4] - along * hy;
            z = pose[5];
            double size = Math.sqrt(x * x + y * y + z * z);
            if (size < 0.1) { x = 0; y = 0; z = -1; size = 1; }
            x /= size; y /= size; z /= size;
        }
        return new float[]{(float) hx, (float) hy, 0, (float) x, (float) y, (float) z};
    }
}
