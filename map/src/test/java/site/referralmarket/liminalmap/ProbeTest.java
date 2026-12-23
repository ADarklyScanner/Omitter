package site.referralmarket.liminalmap;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.List;
import java.util.Random;

/** Close looks at made-up things, heard by a made-up phone with a rough speaker, two microphones and a shaky hand. */
public class ProbeTest {
    private static final double ENDS = 0.155;

    /** things: metres, how loud (1 is a wall), 1 ahead to -1 behind. */
    private static double[][] hear(Chirp chirp, Random r, double[] hand, double hiss, double[]... things) {
        int n = Chirp.PERIOD * (Probe.BLOCK + 2);
        double[] near = new double[n], far = new double[n];
        double phase = 0;
        for (int k = 0; k < Probe.BLOCK + 2; k++) {
            double at = 700 + k * Chirp.PERIOD;
            hand[0] += r.nextGaussian() * 0.0004;
            body(near, chirp, at, 9000);
            body(far, chirp, at + ENDS / 343 * Chirp.RATE, 700);
            for (double[] t : things) {
                double m = t[0] + hand[0] * t[2], loud = 9000 * 0.012 / m * t[1];
                body(near, chirp, at + 2 * m / 343 * Chirp.RATE, loud);
                body(far, chirp, at + (2 * m + ENDS * t[2]) / 343 * Chirp.RATE, loud * 0.8);
            }
        }
        for (int i = 0; i < n; i++) { near[i] += r.nextGaussian() * hiss; far[i] += r.nextGaussian() * hiss; }
        return new double[][]{near, far};
    }

    /** The chirp as a phone's speaker really gives it: three resonances, each a little late. */
    private static void body(double[] into, Chirp c, double at, double loud) {
        double[][] ring = {{0, 1}, {2.3, 0.5}, {5.1, -0.35}, {9.7, 0.2}, {15.2, 0.1}};
        for (double[] g : ring) {
            int whole = (int) Math.floor(at + g[0]);
            double part = at + g[0] - whole;
            for (int i = 0; i < Chirp.LENGTH; i++) for (int s = -3; s <= 4; s++) { // between samples, properly
                double x = part - s, w = Math.abs(x) < 1e-9 ? 1 : Math.sin(Math.PI * x) / (Math.PI * x) * Math.pow(Math.cos(Math.PI * x / 10), 2);
                int j = whole + i + s;
                if (j >= 0 && j < into.length) into[j] += c.cos[i] * loud * g[1] * w;
            }
        }
    }

    private static List<Probe.Echo> look(Chirp chirp, long seed, double hiss, double[]... things) {
        Random r = new Random(seed);
        Probe p = new Probe(chirp);
        double[] hand = {0};
        for (int i = 0; i < 4; i++) { double[][] h = hear(chirp, r, hand, hiss, things); assertTrue(p.add(h[0], h[1])); }
        List<Probe.Echo> e = p.echoes();
        StringBuilder b = new StringBuilder(chirp.name + ", steady " + Math.round(p.steady * 100) + "%:");
        for (Probe.Echo x : e) b.append(String.format(" %.3f m %.0f dB %.1f%s;", x.metres, x.clear, x.facing, x.again ? " again" : ""));
        System.out.println(b);
        return e;
    }

    private static Probe.Echo at(List<Probe.Echo> all, double metres) {
        for (Probe.Echo e : all) if (Math.abs(e.metres - metres) < 0.02) return e;
        fail("nothing at " + metres);
        return null;
    }

    @Test public void findsHowDeepAHoleGoes() {
        for (long seed = 1; seed < 4; seed++) {
            for (Chirp c : new Chirp[]{Chirp.wide(), Chirp.silent()}) {
                List<Probe.Echo> e = look(c, seed, 12, new double[]{0.37, 0.15, 1}, new double[]{1.04, 0.5, 1});
                assertTrue(at(e, 0.37).ahead());
                assertTrue(at(e, 1.04).ahead());
                assertEquals(2, e.size());
            }
        }
    }

    @Test public void tellsAheadFromBehindAndBeside() {
        for (long seed = 1; seed < 4; seed++) {
            List<Probe.Echo> e = look(Chirp.wide(), seed, 12, new double[]{0.9, 0.6, 1}, new double[]{0.6, 0.4, -1}, new double[]{1.5, 0.8, 0});
            assertTrue(at(e, 0.9).facing > 0.8);
            assertTrue(at(e, 0.6).facing < -0.8);
            assertEquals(0, at(e, 1.5).facing, 0.2);
        }
    }

    @Test public void theWideSweepSplitsThingsCloseTogether() {
        for (double gap : new double[]{0.012, 0.015, 0.02, 0.03}) {
            int wide = 0, silent = 0;
            for (long seed = 1; seed < 6; seed++) {
                wide += look(Chirp.wide(), seed, 12, new double[]{0.8, 0.4, 1}, new double[]{0.8 + gap, 0.4, 1}).size() == 2 ? 1 : 0;
                silent += look(Chirp.silent(), seed, 12, new double[]{0.8, 0.4, 1}, new double[]{0.8 + gap, 0.4, 1}).size() == 2 ? 1 : 0;
            }
            System.out.println(Math.round(gap * 1000) + " mm apart: wide " + wide + " of 5, silent " + silent + " of 5");
            if (gap > 0.018) assertTrue(wide >= 4);
        }
    }

    @Test public void anEmptyRoomSaysNothing() {
        for (long seed = 1; seed < 8; seed++) assertEquals(0, look(Chirp.wide(), seed, 40).size());
        assertFalse(new Probe(Chirp.wide()).add(new double[Chirp.PERIOD * 7], null));
    }

    @Test public void faintThingsShowAfterAddingUp() {
        for (long seed = 1; seed < 4; seed++) at(look(Chirp.wide(), seed, 25, new double[]{2.2, 0.4, 1}), 2.2);
    }
}
