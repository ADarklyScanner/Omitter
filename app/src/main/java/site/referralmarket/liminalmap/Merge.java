package site.referralmarket.liminalmap;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Puts several walks of one place into one map. Walks that add nothing are left out, the rest are laid on the
 * cleanest one, and any that won't go are named with the reason. The walks themselves are only read.
 */
final class Merge {
    /** A walk, read from the start as often as needed. */
    interface Source { void read(Consumer<String> each); }

    static final int IN = 0, SAME_WALK = 1, STILL = 2, NO_MATCH = 3, STRANGERS = 4, SHORT = 5, PARTLY = 6;
    private static final double STILL_METRES = 2; // corner to corner of everywhere it went; turning on the spot swings the phone less than this
    private static final double REPEAT = 0.8; // of a walk's readings already there

    /** One walk, or one good stretch of it, and where it goes. */
    private static final class Laid {
        final Source walk; final long[] piece; final double stride; Same way;
        Laid(Source walk, long[] piece, double stride) { this.walk = walk; this.piece = piece; this.stride = stride; }
    }

    private final List<Source> walks;
    private final List<Laid> laid = new ArrayList<>();
    final int[] why;
    int base = -1;

    private Merge(List<Source> walks) {
        this.walks = walks;
        why = new int[walks.size()];
    }

    /** How many walks went in, the one they were laid on included. */
    int count() {
        int n = 0;
        for (int w : why) if (w == IN || w == PARTLY) n++;
        return n;
    }

    /** True when there is something to write: more than the cleanest walk by itself. */
    boolean made() { return laid.size() > 1; }

    static Merge of(List<Source> walks) {
        Merge m = new Merge(walks);
        m.plan();
        return m;
    }

    private void plan() {
        int n = walks.size();
        List<Set<Long>> readings = new ArrayList<>();
        Mapper.Picture[] alone = new Mapper.Picture[n];
        List<List<long[]>> pieces = new ArrayList<>();
        boolean[] camera = new boolean[n];
        for (int i = 0; i < n; i++) {
            Set<Long> own = new HashSet<>(); // a number for each, the lines themselves would fill the phone
            Mapper mapper = new Mapper();
            Breaks breaks = new Breaks();
            int at = i;
            walks.get(i).read(line -> {
                mapper.line(line);
                breaks.line(line);
                if (line.startsWith("C\t")) camera[at] = true;
                if (line.length() > 2 && line.charAt(1) == '\t' && "EMCS".indexOf(line.charAt(0)) >= 0) own.add(number(line));
            });
            readings.add(own);
            alone[i] = mapper.picture(true);
            pieces.add(breaks.pieces());
        }

        // the fullest first, so it is a copy or a part of it that gets left out and not the other way round
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < n; i++) order.add(i);
        order.sort((a, b) -> readings.get(b).size() - readings.get(a).size());
        Set<Long> have = new HashSet<>();
        List<Integer> waiting = new ArrayList<>();
        for (int i : order) {
            Set<Long> own = readings.get(i);
            int there = 0;
            for (Long line : own) if (have.contains(line)) there++;
            if (!own.isEmpty() && there >= own.size() * REPEAT) why[i] = SAME_WALK;
            else if (spread(alone[i].path) < STILL_METRES) why[i] = STILL;
            else { waiting.add(i); have.addAll(own); }
        }
        readings.clear();
        have.clear();
        if (waiting.isEmpty()) return;

        // the cleanest: the most walls, and counted for less when the camera lost its place in it
        for (int i : waiting)
            if (base < 0 || clean(alone[i], pieces.get(i)) > clean(alone[base], pieces.get(base))) base = i;
        waiting.remove(Integer.valueOf(base));
        laid.add(new Laid(walks.get(base), null, 1));

        Mapper.Picture whole = alone[base];
        for (boolean more = true; more && !waiting.isEmpty(); ) { // one that didn't match may, once others have filled in the walls
            List<Laid> fit = new ArrayList<>();
            for (int i : new ArrayList<>(waiting)) {
                Laid one = new Laid(walks.get(i), null, 1);
                one.way = Same.find(whole, alone[i]);
                if (!one.way.sure() && !one.way.strangers && !camera[i]) one = resized(whole, walks.get(i), one);
                if (!one.way.sure()) {
                    why[i] = one.way.strangers ? STRANGERS : one.way.little ? SHORT : NO_MATCH;
                    continue;
                }
                why[i] = IN;
                fit.add(one);
                waiting.remove(Integer.valueOf(i));
            }
            more = !fit.isEmpty();
            laid.addAll(fit);
            if (more && !waiting.isEmpty()) whole = picture(laid);
        }

        // a walk the camera lost its place in can still have good stretches
        for (int i : waiting) {
            if (why[i] == STRANGERS) continue;
            for (long[] piece : pieces.get(i)) {
                Laid one = new Laid(walks.get(i), piece, 1);
                one.way = Same.find(whole, picture(java.util.Collections.singletonList(one)));
                if (!one.way.sure()) continue;
                laid.add(one);
                why[i] = PARTLY;
            }
        }
    }

    private static double spread(float[] path) {
        double x1 = 1e9, y1 = 1e9, x2 = -1e9, y2 = -1e9;
        for (int i = 0; i < path.length; i += 3) {
            x1 = Math.min(x1, path[i]); x2 = Math.max(x2, path[i]);
            y1 = Math.min(y1, path[i + 1]); y2 = Math.max(y2, path[i + 1]);
        }
        return path.length == 0 ? 0 : Math.hypot(x2 - x1, y2 - y1);
    }

    private static long number(String line) {
        long h = 0xcbf29ce484222325L;
        for (int i = 0; i < line.length(); i++) h = (h ^ line.charAt(i)) * 0x100000001b3L;
        return h;
    }

    /** Without the camera the length of a step is a guess, so a longer and a shorter one are tried too. */
    private Laid resized(Mapper.Picture whole, Source walk, Laid as) {
        for (double stride : new double[]{0.9, 1.1}) {
            Laid one = new Laid(walk, null, stride);
            one.way = Same.find(whole, picture(java.util.Collections.singletonList(one)));
            if (one.way.sure()) return one;
        }
        return as;
    }

    private static double clean(Mapper.Picture p, List<long[]> pieces) {
        return (p.walls.length / 4 + p.shape.length / 4 + p.metres) * (pieces.isEmpty() ? 1 : 0.5);
    }

    private static Mapper.Picture picture(List<Laid> these) {
        Mapper m = new Mapper();
        for (Laid one : these) feed(one, m::line);
        return m.picture(true);
    }

    /** The lines of one walk as they go into the whole. */
    private static void feed(Laid one, Consumer<String> each) {
        Same way = one.way;
        if (way != null) each.accept(Mapper.join(way.x, way.y, way.turn));
        one.walk.read(line -> {
            if (one.piece != null && (line.startsWith("N\t") || !Breaks.in(line, one.piece))) return;
            if (one.stride != 1) line = longer(line, one.stride);
            each.accept(way == null ? line : way.line(line));
        });
    }

    private static String longer(String line, double by) {
        if (!line.startsWith("S\t")) return line;
        String[] p = line.split("\t", -1);
        try {
            p[3] = String.format(Locale.US, "%.3f", Double.parseDouble(p[3]) * by);
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            return line;
        }
        return String.join("\t", p);
    }

    /** The merged map, line by line. */
    void write(Consumer<String> out) {
        for (Laid one : laid) feed(one, out);
    }

    /** Why a walk was left out, in words. */
    static String said(int why) {
        switch (why) {
            case SAME_WALK: return "already in it";
            case STILL: return "barely moved";
            case STRANGERS: return "none of the same Wi-Fi";
            case SHORT: return "too short to match";
            case PARTLY: return "only part of it matched";
            default: return "walls don't match";
        }
    }
}
