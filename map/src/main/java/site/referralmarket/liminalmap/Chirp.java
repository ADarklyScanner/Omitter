package site.referralmarket.liminalmap;

/** The sound sent out to find walls: 3 ms, sliding up in pitch, faded at both ends. */
final class Chirp {
    static final int RATE = 48000, LENGTH = 144, PERIOD = 5760; // one every 0.12 seconds
    final double[] cos = new double[LENGTH], sin = new double[LENGTH];

    final String name;
    final int lowHz, highHz;

    private Chirp(String name, int lowHz, int highHz) {
        this.name = name;
        this.lowHz = lowHz;
        this.highHz = highHz;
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
    static Chirp audibleLow() { return new Chirp("audible low", 4000, 12000); }
    static Chirp audibleHigh() { return new Chirp("audible high", 12000, 18000); }

    /** As many pitches as a phone speaker can manage, which tells things apart that are closer together. Sounds like a tick. */
    static Chirp wide() { return new Chirp("wide", 2500, 22000); }

    /** Too high for most adults, though not for pets. */
    static Chirp silent() { return new Chirp("silent", 17500, 22000); }
    static Chirp silentNarrow() { return new Chirp("silent narrow", 18000, 21000); }
    static Chirp silentHigh() { return new Chirp("silent high", 19000, 23000); }
}
