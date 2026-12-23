package site.referralmarket.liminalmap;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Which chirps there are to try, and how to tell which one does best where the phone is. */
final class Tuning {
    /** Echoes come back about 50 dB weaker than the chirp itself, so there has to be that much room above the noise. */
    static final double CLEAR = 52;
    /** How far a wall's echo has to stand above the rest before it counts as heard. */
    static final double WALL = 10;

    private Tuning() { }

    static List<Chirp> silent() { return Arrays.asList(Chirp.silent(), Chirp.silentNarrow(), Chirp.silentHigh()); }

    static List<Chirp> audible() { return Arrays.asList(Chirp.audible(), Chirp.audibleLow(), Chirp.audibleHigh(), Chirp.wide()); }

    /** The one with this name, or null. */
    static Chirp named(String name) {
        for (Chirp c : silent()) if (c.name.equals(name)) return c;
        for (Chirp c : audible()) if (c.name.equals(name)) return c;
        return null;
    }

    /** What one stretch of recording says about a chirp. */
    static final class Heard {
        final double direct, clear, wall; // loudness of the chirp itself; dB above the rest; dB of a wall about 3 ft off
        final int pings;
        Heard(double direct, double clear, double wall, int pings) { this.direct = direct; this.clear = clear; this.wall = wall; this.pings = pings; }
    }

    static Heard judge(Chirp chirp, short[] samples, int offset, int stride, int frames) {
        final List<Double> strength = new ArrayList<>(), clear = new ArrayList<>(), wall = new ArrayList<>();
        Sonar sonar = new Sonar(chirp, new Sonar.Listener() {
            @Override public void ping(long at, double direct, double quiet, double high, byte[] profile) {
                strength.add(direct);
                double sum = 0, most = 0;
                for (int b = profile.length - 60; b < profile.length; b++) sum += Sonar.unpack(profile[b]) / 60;
                for (int b = Sonar.bin(0.65); b <= Sonar.bin(1.2); b++) most = Math.max(most, Sonar.unpack(profile[b]));
                clear.add(-20 * Math.log10(sum + 1e-6));
                wall.add(20 * Math.log10((most + 1e-6) / (sum + 1e-6)));
            }
            @Override public void deaf() { }
        });
        sonar.feed(samples, offset, stride, frames);
        if (strength.size() < 3) return new Heard(0, 0, 0, strength.size());
        return new Heard(middle(strength), middle(clear), middle(wall), strength.size());
    }

    private static double middle(List<Double> of) {
        Collections.sort(of);
        return of.get(of.size() / 2);
    }
}
