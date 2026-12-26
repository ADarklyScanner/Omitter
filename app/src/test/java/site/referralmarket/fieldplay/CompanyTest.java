package site.referralmarket.fieldplay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import org.junit.Test;

public class CompanyTest {
    private static Set<String> of(String... names) { return new HashSet<>(Arrays.asList(names)); }

    @Test public void aPlaceIsToldByWhatIsInReach() {
        Company c = new Company();
        int home = c.place(of("a", "b", "c", "d", "e"));
        assertEquals(home, c.place(of("a", "b", "x", "y", "z")));
        int shop = c.place(of("m", "n", "o", "p"));
        assertFalse(home == shop);
        assertEquals(-1, c.place(of("a", "b")));
    }

    @Test public void whatIsEverywhereGoesWithYou() {
        Company c = new Company();
        for (int place = 0; place < 3; place++) c.heard("Bluetooth|watch", place, false);
        c.heard("Wi-Fi|the neighbour", 0, false);
        c.heard("Wi-Fi|the neighbour", 0, false);
        c.heard("Bluetooth|dash cam", -1, true);
        c.heard("Bluetooth|dash cam", 1, false);
        c.heard("Bluetooth|a passing car", -1, true);
        assertTrue(c.goesWithYou("Bluetooth|watch"));
        assertFalse(c.goesWithYou("Wi-Fi|the neighbour"));
        assertTrue(c.goesWithYou("Bluetooth|dash cam"));
        assertFalse(c.goesWithYou("Bluetooth|a passing car"));

        Company again = new Company();
        c.place(of("a", "b", "c", "d"));
        for (String line : c.lines()) again.read(line);
        assertTrue(again.goesWithYou("Bluetooth|watch"));
        assertEquals(0, again.place(of("a", "b", "c", "d")));
    }
}
