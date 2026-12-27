package site.referralmarket.liminalmap;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

public class SensingTest {
    @Test public void aChangeOfMindDoesNotMoveTheMagneticMap() {
        Steady s = new Steady();
        assertEquals(20, s.take(new float[]{60, 5, -40, 40, 5, 0}, 1)[0], 0); // still finding out
        assertEquals(25, s.take(new float[]{60, 5, -40, 35, 5, 0}, 3)[0], 0);
        assertEquals(26, s.take(new float[]{61, 5, -40, 10, 5, 0}, 3)[0], 0); // jumped by 25, and the reading only by 1
        assertTrue(s.news);
        assertEquals(26, s.take(new float[]{61, 5, -40, 10, 5, 0}, 1)[0], 0);
        assertFalse(s.news);
        s.take(new float[]{61, 5, -40, 10, 5, 0}, 0); // Android gave up and the phone gets waved about
        assertEquals(49, s.take(new float[]{61, 5, -40, 12, 5, 0}, 3)[0], 0);
    }

    @Test public void hearsWallsAtTheRightDistance() {
        hears(Chirp.silent());
        hears(Chirp.audible());
    }

    private static void hears(Chirp chirp) {
        PretendHome home = new PretendHome(3, new double[][]{{2, -9, -9, 2.1, 9, 9}}); // one wall, 2 m ahead
        List<double[]> found = new ArrayList<>();
        Echoes echoes = new Echoes();
        Sonar sonar = new Sonar(chirp, new Sonar.Listener() {
            @Override public void ping(long at, double direct, double quiet, double high, byte[] profile) { found.add(echoes.pick(profile, false)); }
            @Override public void deaf() { fail("cannot hear itself"); }
        });
        for (int i = 0; i < 40; i++) {
            short[] s = home.hear(chirp, new double[]{0, 0, 1.2}, new float[]{1, 0, 0}, 12);
            sonar.feed(s, 0, 1, s.length);
        }
        int right = 0, wrong = 0;
        for (double[] f : found) for (int i = 0; i < f.length; i += 2) if (Math.abs(f[i] - 2) < 0.06) right++; else wrong++;
        assertTrue(found.size() + " pings, " + right + " right, " + wrong + " wrong", right > 26 && wrong < 6);
    }

    @Test public void noticesAWhineTooHighToHear() {
        double[] level = new double[2];
        for (int whine = 0; whine < 2; whine++) {
            int w = whine;
            PretendHome home = new PretendHome(3, new double[][]{{2, -9, -9, 2.1, 9, 9}});
            Sonar sonar = new Sonar(Chirp.silent(), new Sonar.Listener() {
                @Override public void ping(long at, double direct, double quiet, double high, byte[] profile) { level[w] = high; }
                @Override public void deaf() { }
            });
            for (int i = 0; i < 10; i++) {
                short[] s = home.hear(Chirp.silent(), new double[]{0, 0, 1.2}, new float[]{1, 0, 0}, 12);
                for (int j = 0; j < s.length; j++) s[j] += (short) (w * 60 * Math.sin(2 * Math.PI * 20130 * (i * s.length + j) / Chirp.RATE));
                sonar.feed(s, 0, 1, s.length);
            }
        }
        assertTrue(level[0] + " then " + level[1], level[1] > level[0] + 10);
    }

    @Test public void silenceIsReportedNotMapped() {
        int[] deaf = {0};
        Sonar sonar = new Sonar(Chirp.audible(), new Sonar.Listener() {
            @Override public void ping(long at, double direct, double quiet, double high, byte[] profile) { fail("heard a chirp in noise"); }
            @Override public void deaf() { deaf[0]++; }
        });
        Random r = new Random(1);
        short[] s = new short[Chirp.RATE * 3];
        for (int i = 0; i < s.length; i++) s[i] = (short) (r.nextGaussian() * 400);
        sonar.feed(s, 0, 1, s.length);
        sonar.feed(new short[Chirp.RATE], 0, 1, Chirp.RATE);
        assertTrue(deaf[0] > 20);
    }

    /** A phone turned yaw around, then tipped by tilt and roll. */
    private static float[] turned(double yaw, double tilt, double roll) {
        double cy = Math.cos(yaw), sy = Math.sin(yaw), ct = Math.cos(tilt), st = Math.sin(tilt), cr = Math.cos(roll), sr = Math.sin(roll);
        double[][] z = {{cy, -sy, 0}, {sy, cy, 0}, {0, 0, 1}}, x = {{1, 0, 0}, {0, ct, -st}, {0, st, ct}}, y = {{cr, 0, sr}, {0, 1, 0}, {-sr, 0, cr}};
        double[][] m = times(times(z, x), y);
        float[] out = new float[9];
        for (int i = 0; i < 9; i++) out[i] = (float) m[i / 3][i % 3];
        return out;
    }

    private static double[][] times(double[][] a, double[][] b) {
        double[][] c = new double[3][3];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) for (int k = 0; k < 3; k++) c[i][j] += a[i][k] * b[k][j];
        return c;
    }

    /** Ends of a square walk: how many steps, and how far from the start it thinks it ended. */
    private static double[] square(boolean pocket, double beat, double bounce) {
        double[] end = new double[3];
        Walker w = new Walker((ms, heading, length) -> { end[0]++; end[1] += Math.cos(heading) * length; end[2] += Math.sin(heading) * length; });
        Random r = new Random(7);
        w.pocket(pocket, 0);
        double tilt = pocket ? 1.4 : 0.2, roll = pocket ? 0.5 : 0;
        for (int i = 0; i < 4 * 1200; i++) { // 12 seconds a side, 100 readings a second
            long ms = 5000 + i * 10;
            double t = i / 100.0, side = Math.min(3, t / 12), yaw = Math.floor(side) * Math.PI / 2 - Math.PI / 2 * Math.max(0, 1 - (t % 12) / 0.8) * (t < 12 ? 0 : 1);
            double swing = pocket ? 0.35 * Math.sin(Math.PI * beat * t) : 0.05 * Math.sin(2 * Math.PI * beat * t);
            w.rotation(ms, turned(yaw + swing * 0.3, tilt + swing, roll));
            w.accel(ms, 9.81 + bounce * Math.sin(2 * Math.PI * beat * t) + 0.5 * Math.sin(4 * Math.PI * beat * t + 1) + r.nextGaussian() * 0.4);
        }
        return new double[]{end[0], Math.hypot(end[1], end[2])};
    }

    @Test public void countsStepsAndComesBackAround() {
        for (boolean pocket : new boolean[]{false, true}) {
            for (double beat : new double[]{1.5, 1.9, 2.2}) {
                double[] got = square(pocket, beat, pocket ? 3.5 : 2);
                double real = 48 * beat;
                assertEquals("steps, pocket " + pocket + ", beat " + beat, real, got[0], real * 0.06 + 2);
                assertTrue("ended " + got[1] + " m off, pocket " + pocket + ", beat " + beat, got[1] < 2.5);
            }
        }
    }

    @Test public void standingAndSweepingIsNotWalking() {
        int[] steps = {0};
        Walker w = new Walker((ms, heading, length) -> steps[0]++);
        Random r = new Random(2);
        for (int i = 0; i < 3000; i++) {
            long ms = 5000 + i * 10;
            double t = i / 100.0;
            w.rotation(ms, turned(t * 1.0, 0.6 * Math.sin(t * 0.8), 0));
            w.accel(ms, 9.81 + 0.4 * 0.6 * 0.64 * Math.sin(t * 0.8) + r.nextGaussian() * 0.25);
        }
        assertTrue(steps[0] + " steps while standing", steps[0] < 3);
    }

    @Test public void aSharpShakeThatGoesNowhereIsNotAStep() {
        int[] steps = {0};
        Walker w = new Walker((ms, heading, length) -> steps[0]++);
        for (int i = 0; i < 2000; i++) {
            long ms = 5000 + i * 10;
            w.rotation(ms, turned(0, 0.2, 0));
            // as hard as a footfall and as often, but over in a fifth of the time
            w.accel(ms, 9.81 + (i % 50 < 20 ? 2 * Math.cos(2 * Math.PI * i / 20.0) : 0));
        }
        assertEquals(0, steps[0]);
    }

    @Test public void findsADevice() {
        Random r = new Random(4);
        for (int go = 0; go < 6; go++) {
            double x = r.nextDouble() * 8, y = r.nextDouble() * 6;
            List<double[]> heard = new ArrayList<>();
            for (int i = 0; i < 300; i++) {
                double a = i / 300.0 * 4, px = a < 1 ? 1 + 6 * a : a < 2 ? 7 : a < 3 ? 7 - 6 * (a - 2) : 1, py = a < 1 ? 1 : a < 2 ? 1 + 4 * (a - 1) : a < 3 ? 5 : 5 - 4 * (a - 3);
                heard.add(new double[]{px, py, -50 - 22 * Math.log10(Math.max(0.3, Math.hypot(px - x, py - y))) + r.nextGaussian() * 5});
            }
            double[] got = Locate.find(heard);
            assertNotNull(got);
            assertTrue("off by " + Math.hypot(got[0] - x, got[1] - y) + ", said " + got[2], Math.hypot(got[0] - x, got[1] - y) < Math.max(1.2, got[2] * 2.5));
        }
        assertNull("standing still is not enough", Locate.find(heardFrom(2, 2)));
    }

    private static List<double[]> heardFrom(double x, double y) {
        List<double[]> list = new ArrayList<>();
        for (int i = 0; i < 50; i++) list.add(new double[]{x, y, -60});
        return list;
    }
}
