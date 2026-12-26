package site.referralmarket.liminalmap;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class MergeTest {
    private static Merge.Source of(List<String> lines) { return each -> { for (String l : lines) each.accept(l); }; }

    private static Mapper map(Merge merge) {
        Mapper m = new Mapper();
        merge.write(m::line);
        return m;
    }

    @Test public void leavesOutWhatAddsNothing() {
        Walk a = MapperTest.furnished(1, 0), b = MapperTest.furnished(1, 1);
        Walk still = new Walk(MapperTest.room(3), 2, 2);
        still.camera = true;
        for (int i = 0; i < 4; i++) still.sweep();
        List<String> half = new ArrayList<>(a.lines.subList(0, a.lines.size() / 2));
        Merge merge = Merge.of(Arrays.asList(of(half), of(a.lines), of(still.lines), of(b.lines), of(a.lines)));
        assertEquals(Merge.SAME_WALK, merge.why[0]);
        assertEquals(Merge.STILL, merge.why[2]);
        assertEquals("one copy of the walk that was given twice", 1, (merge.why[1] == Merge.SAME_WALK ? 1 : 0) + (merge.why[4] == Merge.SAME_WALK ? 1 : 0));
        assertEquals(Merge.IN, merge.why[3]);
        assertEquals(2, merge.count());
        assertTrue(merge.made());
        assertEquals(2, map(merge).picture(true).walks);
    }

    @Test public void aMergedMapDoesNotTakeItsOwnWalkTwice() {
        Walk a = MapperTest.furnished(1, 0), b = MapperTest.furnished(1, 1);
        List<String> both = new ArrayList<>();
        Merge.of(Arrays.asList(of(a.lines), of(b.lines))).write(both::add);
        Merge again = Merge.of(Arrays.asList(of(b.lines), of(both)));
        assertEquals(Merge.SAME_WALK, again.why[0]);
        assertFalse(again.made());
    }

    @Test public void anotherPlaceIsNamedAndLeftOut() {
        Walk a = MapperTest.furnished(1, 0), b = MapperTest.furnished(1, 1), other = MapperTest.furnished(2, 0);
        Merge merge = Merge.of(Arrays.asList(of(a.lines), of(other.lines), of(b.lines)));
        assertEquals(2, merge.count());
        int out = 0;
        for (int why : merge.why) if (why == Merge.NO_MATCH) out++;
        assertEquals(1, out);
    }

    /** Something only one of several walks saw isn't part of the room. */
    @Test public void oneWalkCannotOutvoteTheRest() {
        int alone = chair(1), outvoted = chair(3);
        assertTrue("a chair in the only walk is drawn", alone > 0);
        assertTrue("one of three walks saw a chair: " + outvoted + " of " + alone, outvoted * 10 <= alone);
    }

    /** Round a big empty room, so there is nothing near the middle of it to agree with. */
    private static Walk empty() {
        Walk w = new Walk(new PretendHome(5, PretendHome.room(6, 5, 2.5)), 1, 1);
        w.camera = true;
        for (int i = 0; i < 2; i++) { w.to(5, 1); w.sweep(); w.to(5, 4); w.to(1, 4); w.sweep(); w.to(1, 1); }
        return w;
    }

    /** How many dots are drawn where only the first of this many walks saw something. */
    private static int chair(int walks) {
        Walk first = empty();
        List<String> all = new ArrayList<>(first.lines);
        double[] at = first.eye(3, 2.5); // the middle, as that camera counts
        float[] points = new float[60];
        for (int i = 0; i < 20; i++) {
            points[i * 3] = (float) at[0] + 0.01f * (i % 2);
            points[i * 3 + 1] = (float) at[1];
            points[i * 3 + 2] = 0.3f; // chest high, with no wall within a couple of metres
        }
        for (int i = 0; i < 4; i++) all.add(Mapper.shape(first.ms, points));
        for (int i = 1; i < walks; i++) { all.add(Mapper.again()); all.addAll(empty().lines); }
        Mapper m = new Mapper();
        for (String l : all) m.line(l);
        float[] shape = m.picture(true).shape;
        int n = 0;
        for (int i = 0; i < shape.length; i += 4) // counted from where the camera began
            if (Math.hypot(shape[i] - 1.6, shape[i + 1] - 1.5) < 0.6 && Math.abs(shape[i + 2] - 1.5) < 0.3) n++;
        return n;
    }
}
