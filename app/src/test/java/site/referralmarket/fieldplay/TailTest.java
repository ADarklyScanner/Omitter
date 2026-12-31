package site.referralmarket.fieldplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Collections;

import org.junit.Test;

public class TailTest {
    private static final long MINUTE = 60_000L;

    private static long stay(Tail t, String key, double lat, long from, int minutes) {
        int spot = t.spot(new double[]{lat, -119.8}, Collections.emptySet());
        for (int i = 0; i <= minutes; i++) t.heard(key, spot, false, from + i * MINUTE);
        return from + (minutes + 60) * MINUTE;
    }

    @Test public void aWeekInOneHotelIsOnePlace() {
        Tail t = new Tail();
        t.watch("tv", "TV", 0);
        long at = MINUTE;
        for (int day = 0; day < 7; day++) at = stay(t, "tv", 39.5 + (day % 2) * 0.0005, at, 600);
        Tail.Watched w = t.watched.get("tv");
        assertEquals(1, w.at.size());
        assertEquals(7, w.times);
        assertEquals(7 * 600 * MINUTE, w.ms);
        assertFalse(t.concerning(w));
    }

    @Test public void allOverTownIsWorthALook() {
        Tail t = new Tail();
        t.watch("tag", "Tag", 0);
        long at = stay(t, "tag", 39.50, MINUTE, 20);
        at = stay(t, "tag", 39.52, at, 20);
        assertFalse(t.concerning(t.watched.get("tag"))); // two places isn't enough
        stay(t, "tag", 39.54, at, 20);
        assertTrue(t.concerning(t.watched.get("tag")));

        Tail again = new Tail();
        for (String line : t.lines()) again.read(line);
        assertEquals(t.lines(), again.lines());
        assertTrue(again.concerning(again.watched.get("tag")));
    }
}
