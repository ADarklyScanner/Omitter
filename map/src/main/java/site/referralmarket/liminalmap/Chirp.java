package site.referralmarket.liminalmap;

/** The sound sent out to find walls: 3 ms, sliding up in pitch, faded at both ends. */
final class Chirp {
    static final int RATE = 48000, LENGTH = 144, PERIOD = 5760; // one every 0.12 seconds
    final double[] cos = new double[LENGTH], sin = new double[LENGTH];

    final String name;

    private Chirp(String name, double lowHz, double highHz) {
        this.name = name;
        double seconds = LENGTH / (double) RATE;
        for (int i = 0; i < LENGTH; i++) {
            double t = i / (double) RATE;
            double angle = 2 * Math.PI * (lowHz * t + (highHz - lowHz) * t * t / (2 * seconds));
            double fade = Math.sin(Math.PI * (i + 0.5) / LENGTH);
            cos[i] = Math.cos(angle) * fade;
            sin[i] = Math.sin(angle) * fade;
        }
    }

    /** Anyone can hear it. Phone speakers are strong here. */
    static Chirp audible() { return new Chirp("audible", 8000, 16000); }

    /** Too high for most adults, though not for pets. */
    static Chirp silent() { return new Chirp("silent", 17500, 22000); }
}
