package site.referralmarket.liminalmap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.util.Collections;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.Test;
import org.w3c.dom.Document;

public class PlansTest {
    private static Room room() {
        Room r = new Room();
        r.lines = new float[]{0, 0, 4, 0, 0, 1, 4, 0, 4, 3, 0, 1, 4, 3, 0, 3, 0, 1, 0, 3, 0, 0, 0, 1};
        return r;
    }

    @Test public void theDrawingIsSoundXmlWithEveryWallAndName() throws Exception {
        String svg = Plans.svg(room(), new float[]{1, 1, 0, 2, 1, 0, 3, 2, 0}, new boolean[]{false, false, true},
                Collections.singletonList(new Mapper.Named(1, 1, 0, "Desk & <chair>")), "Home, about 13 × 10 ft");
        Document d = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream(svg.getBytes("UTF-8")));
        assertEquals(4, d.getElementsByTagName("line").getLength());
        assertEquals(2, d.getElementsByTagName("polyline").getLength());
        assertTrue(svg.contains("13.1 ft") && svg.contains("Desk &amp; &lt;chair&gt;"));
    }

    @Test public void theModelHasABoxForEveryWallAndAFloor() {
        String obj = Plans.obj(room());
        int points = 0, faces = 0, most = 0;
        for (String line : obj.split("\n")) {
            if (line.startsWith("v ")) points++;
            if (!line.startsWith("f ")) continue;
            faces++;
            for (String n : line.substring(2).split(" ")) most = Math.max(most, Integer.parseInt(n));
        }
        assertEquals(4 * 8 + 4, points);
        assertEquals(4 * 6 + 1, faces);
        assertEquals(points, most);
    }
}
