package site.referralmarket.fieldplay;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

public class DoubtTest {
    @Test public void onlyRealSignsAreSpokenOf() {
        assertNull(Doubt.about(-1, 9, false)); // picked by itself, so going places is what yours does
        assertNull(Doubt.about(1, 2, false));
        assertNotNull(Doubt.about(1, 3, false));
        assertNotNull(Doubt.about(-1, 0, true));
    }
}
