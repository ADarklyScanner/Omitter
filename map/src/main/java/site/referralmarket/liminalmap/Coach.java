package site.referralmarket.liminalmap;

import java.util.ArrayDeque;

/** Says when a walk is going too fast to come out well. */
final class Coach {
    static final String TURN = "Turn more slowly", PACE = "Slow down a little";
    private final ArrayDeque<double[]> lately = new ArrayDeque<>(); // time, heading or NaN, metres walked
    private String hint = "";
    private long until;

    /** pose is as in Hold, or null. Empty when there is nothing to say. */
    String say(long ms, float[] pose, double metres) {
        double heading = pose == null || Math.hypot(pose[0], pose[1]) < 0.4 ? Double.NaN : Math.atan2(pose[1], pose[0]);
        lately.add(new double[]{ms, heading, metres});
        while (ms - lately.peekFirst()[0] > 3000) lately.removeFirst();
        double turned = 0, walked = 0, over = 0;
        for (double[] was : lately) {
            double ago = ms - was[0];
            if (ago >= 400 && ago <= 700 && !Double.isNaN(heading) && !Double.isNaN(was[1]))
                turned = Math.max(turned, Math.abs(Math.IEEEremainder(heading - was[1], 2 * Math.PI)) / ago * 1000);
            if (ago >= 2000 && ago > over) { over = ago; walked = metres - was[2]; }
        }
        String now = turned > Math.toRadians(100) ? TURN : over > 0 && walked / over * 1000 > 0.8 ? PACE : "";
        if (!now.isEmpty()) { hint = now; until = ms + 2500; }
        return ms < until ? hint : "";
    }
}
