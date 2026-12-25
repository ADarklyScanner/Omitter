package site.referralmarket.liminalmap;

/**
 * One microphone for the whole app. While the map needs it for its chirps, whatever else is listening
 * takes its sound from here instead of opening a second one.
 */
public final class Mic {
    public interface Tap {
        /** Sound as the map heard it. above is where this phone's own chirps begin, in Hz, or 0 when it isn't chirping. */
        void sound(short[] samples, int count, int above);
    }

    public static volatile Tap tap;
    private static int holders;
    private static short[] one = new short[0];

    private Mic() { }

    /** The map has the microphone, or is about to take it. */
    public static synchronized boolean taken() { return holders > 0; }

    static synchronized void hold() { holders++; }

    static synchronized void let() { if (holders > 0) holders--; }

    /** Hands on one of the channels of what was just read. */
    static void pass(short[] block, int count, int channels, int channel, int above) {
        Tap to = tap;
        if (to == null || count <= 0) return;
        int n = count / channels, c = Math.min(channel, channels - 1);
        if (one.length < n) one = new short[n];
        for (int i = 0; i < n; i++) one[i] = block[i * channels + c];
        to.sound(one, n, above);
    }
}
