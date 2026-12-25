package site.referralmarket.fieldplay;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HushTest {
    private static double left(double hertz) {
        short[] tone = new short[9600];
        for (int i = 0; i < tone.length; i++) tone[i] = (short) (30000 * Math.sin(2 * Math.PI * hertz * i / 48000));
        Hush hush = new Hush();
        hush.clean(tone, tone.length);
        double sum = 0;
        for (int i = 1000; i < tone.length; i++) sum += (double) tone[i] * tone[i];
        return Math.sqrt(sum / (tone.length - 1000)) / (30000 / Math.sqrt(2));
    }

    @Test public void keepsWhatPeopleHear() {
        for (double hertz : new double[]{60, 1000, 8000, 15000}) assertTrue(hertz + " Hz " + left(hertz), Math.abs(left(hertz) - 1) < 0.05);
    }

    @Test public void stopsTheChirps() {
        for (double hertz : new double[]{17500, 19000, 21000, 23000}) assertTrue(hertz + " Hz " + left(hertz), left(hertz) < 0.001);
    }
}
