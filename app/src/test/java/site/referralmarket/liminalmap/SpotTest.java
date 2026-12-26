package site.referralmarket.liminalmap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

public class SpotTest {
    private static Mapper.Device device(String kind, String name, float... heard) {
        Mapper.Device d = new Mapper.Device();
        d.kind = kind; d.address = "aa:bb:cc:dd:ee:01"; d.name = name; d.heard = heard;
        return d;
    }

    @Test public void aKindThatReachesNowhereNearLeavesNoMadeUpStrength() {
        float[] floor = new float[80 * 5];
        for (int i = 0; i < 80; i++) { floor[i * 5] = i * 0.5f; floor[i * 5 + 4] = 1; }
        List<Mapper.Device> devices = new ArrayList<>();
        devices.add(device(Signals.CELL, "Cell signal", 0, 0, 0, -90, 2, 0, 0, -88, 4, 0, 0, -92));
        java.util.Map<String, float[]> out = Signals.floor(devices, floor, 0);
        float[] cell = out.get(Signals.CELL);
        assertTrue(cell.length > 0 && cell.length < floor.length);
        for (int i = 3; i < cell.length; i += 5) assertTrue("strength " + cell[i], cell[i] > -100);
        assertEquals(cell.length, out.get(Signals.ALL).length);
    }

    @Test public void aTappedSpotSaysWhatWasHeardThereAndByWhatName() {
        Mapper.Picture p = new Mapper.Picture();
        p.devices.add(device(Signals.WIFI, "Home", 0, 0, 0, -50, 0.5f, 0, 0, -60, 9, 9, 0, -30));
        p.names.add(new Mapper.Named(0.2f, 0, 0, "Desk"));
        String all = String.join("\n", Here.tell(p, 0, 0, 0));
        assertTrue(all, all.contains("Name\tDesk"));
        assertTrue(all, all.contains("Strongest here\tHome, -50 dBm"));
        assertTrue(all, all.contains("Heard here\t2 readings of 1 device"));
    }

    @Test public void theStoryOnlyNamesAPlaceYouNamed() {
        Mapper.Picture p = new Mapper.Picture();
        p.devices.add(device(Signals.WIFI, "Home", 1, 1, 0, -40));
        p.signals.put(Signals.WIFI, new float[0]);
        assertEquals("", Here.story(p, Signals.WIFI, d -> d.name));
        p.names.add(new Mapper.Named(1.5f, 1, 0, "Desk"));
        assertEquals("Strongest Wi-Fi is Home, near Desk", Here.story(p, Signals.WIFI, d -> d.name));
    }
}
