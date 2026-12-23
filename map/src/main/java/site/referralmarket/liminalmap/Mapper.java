package site.referralmarket.liminalmap;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Builds the map from one line of text at a time, the same way whether it comes live from the phone or from a
 * saved walk. Everything heard is kept with the step it was heard at, so when laps line up better it all moves along.
 */
final class Mapper {
    static final double CELL = 0.1, FLOOR = 0.25;
    private static final double ARM = 0.4, HAND = 1.2, POCKET = 0.9;

    /** What the picture is drawn from. Never changes once made. */
    static final class Picture {
        float[] walls = {};      // x, y, z, how solid 0 to 1
        float[] magnetic = {};   // x, y, z, average, how solid
        float[] sound = {};
        float[] high = {};       // the part of it above 18,000 Hz
        float[] hum = {};        // how fast the magnetic field flickers
        Map<String, float[]> signals = new HashMap<>(); // by kind: x, y, z, strength 0 to 1 or dBm, how solid
        float[] path = {};       // x, y, z for each step
        float[] me = {0, 0, 1.2f, 1, 0, 0}; // where the phone is and where it points
        List<Device> devices = new ArrayList<>();
        int steps, laps, pings, echoes, walks;
        float strengthNow, humNow, soundNow, highNow, cellNow; // for the list on screen while walking
        int wifiNow, bluetoothNow;
        double metres;

        /** One coloured layer of floor: x, y, z, value, how solid. */
        float[] layer(String name) {
            switch (name) {
                case MAGNETIC: return magnetic;
                case HUM: return hum;
                case SOUND: return sound;
                case HIGH: return high;
                default: return signals.getOrDefault(name, new float[0]);
            }
        }

        /** Takes over the slow parts from the last full picture. */
        void borrow(Picture full) {
            walls = full.walls; magnetic = full.magnetic; sound = full.sound; high = full.high; hum = full.hum;
            signals = full.signals; devices = full.devices;
        }
    }

    static final String MAGNETIC = "Magnetic field", HUM = "Electric hum", SOUND = "Sound", HIGH = "Sound too high to hear";

    static final class Device {
        String kind, address, name;
        int last, best = -200;
        long at; // when it was last heard
        float[] heard = {}; // x, y, z, strength
        double[] place;     // x, y, give or take, or null
        double height;
    }

    private static final class Echo {
        int step; float part, x, y, z; float[] far, loud; boolean pocket; long ms;
    }
    private static final class Reading {
        int step; float part, x, y, z, strength, sound, high, hum; boolean pocket; long ms;
    }
    private static final class Heard {
        int step; float part, x, y, z; int strength; boolean pocket; long ms;
    }

    final Laps laps = new Laps();
    private Echoes echoes = new Echoes();
    private Glide glide = new Glide();
    private final List<Long> times = new ArrayList<>(); // of each step, the start first
    private double slid, slidX, slidY;
    private long glideAt;
    private int idle, run;
    private final List<Echo> kept = new ArrayList<>();
    private final List<Reading> readings = new ArrayList<>();
    private final Map<String, List<Heard>> strengths = new HashMap<>();
    private final Map<String, Device> devices = new HashMap<>();
    private final List<Float> heights = new ArrayList<>(); // of the floor, at each step
    private final List<double[]> lately = new ArrayList<>(); // time, magnetic strength, its upward part
    private double floor, twist, firstHeading;
    private double[] field;
    private int pings, walks = 1;
    private boolean pocket, haveFirst, starting;
    private float sound = Float.NaN, high = Float.NaN, soundLast, highLast;
    private float[] aim = {1, 0, 0};
    private long lastStep = -9999, clock, shift, lastTurnAt;
    private float[] turnedFrom = {1, 0, 0};
    Consumer<String> log = line -> { };
    String chosen = ""; // the device to work out a place for

    Mapper() { heights.add(0f); }

    static String step(long ms, double heading, double length) { return String.format(Locale.US, "S\t%d\t%.4f\t%.3f", ms, heading, length); }
    static String floor(long ms, double z) { return String.format(Locale.US, "Z\t%d\t%.2f", ms, z); }
    static String pocket(long ms, boolean in) { return "P\t" + ms + "\t" + (in ? 1 : 0); }
    static String again() { return "W"; }
    static String ping(long ms, float[] aim, double quiet, double high, byte[] profile) {
        return String.format(Locale.US, "E\t%d\t%.3f\t%.3f\t%.3f\t%.1f\t%.1f\t%s", ms, aim[0], aim[1], aim[2], quiet, high, Base64.getEncoder().encodeToString(profile));
    }
    static String magnet(long ms, float[] aim, double strength, double up, double hum) {
        return String.format(Locale.US, "M\t%d\t%.3f\t%.3f\t%.3f\t%.2f\t%.2f\t%.3f", ms, aim[0], aim[1], aim[2], strength, up, hum);
    }
    static String device(long ms, String kind, String address, int strength, String name) {
        return "D\t" + ms + "\t" + kind + "\t" + address + "\t" + strength + "\t" + (name == null ? "" : name.replaceAll("[\\t\\r\\n]", " "));
    }

    /** Broken or unknown lines are skipped, so a cut-off file still opens. */
    void line(String line) {
        String[] p = line.split("\t", -1);
        try {
            switch (p[0]) {
                case "S": stepped(time(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3])); break;
                case "Z": floor = Double.parseDouble(p[2]); time(p[1]); break;
                case "P": pocket = p[2].equals("1"); glide = new Glide(); echoes = new Echoes(); time(p[1]); field = null; lately.clear(); break;
                case "W": restart(); break;
                case "E": echo(time(p[1]), aim(p), Float.parseFloat(p[5]), Float.parseFloat(p[6]), Base64.getDecoder().decode(p[7])); break;
                case "M": magnetic(time(p[1]), aim(p), Double.parseDouble(p[5]), Double.parseDouble(p[6]), Float.parseFloat(p[7])); break;
                case "D": device(p); break;
                case "A": break; // raw shaking, kept in the file only
                default: return;
            }
        } catch (IllegalArgumentException | ArrayIndexOutOfBoundsException e) {
            return;
        }
        log.accept(line);
    }

    /** Later walks carry on from the clock of the ones before. */
    private long time(String ms) {
        clock = Long.parseLong(ms) + shift;
        if (times.isEmpty()) times.add(clock);
        return clock;
    }

    private float[] aim(String[] p) {
        float x = Float.parseFloat(p[2]), y = Float.parseFloat(p[3]), z = Float.parseFloat(p[4]);
        float c = (float) Math.cos(twist), s = (float) Math.sin(twist);
        return aim = new float[]{x * c - y * s, x * s + y * c, z};
    }

    private void restart() {
        if (laps.count() == 0) return;
        laps.again();
        heights.add(0f);
        times.add(clock + 60000);
        twist = 0;
        glide = new Glide();
        echoes = new Echoes();
        slid = slidX = slidY = 0;
        floor = 0;
        shift = clock + 60000;
        walks++;
        starting = true;
        pocket = false;
        field = null;
        lately.clear();
    }

    private void stepped(long ms, double heading, double length) {
        lastStep = ms;
        slid = slidX = slidY = 0; // a felt step already covers it
        felt.add(new double[]{ms, length});
        if (felt.size() > 40) felt.remove(0);
        node(ms, heading + twist, length * stride);
        laps.guessed();
        if (stride != 1) laps.stride(stride);
    }

    private void node(long ms, double heading, double length) {
        if (!haveFirst) { firstHeading = heading; haveFirst = true; }
        if (starting) {
            double off = firstHeading - heading - laps.turned(laps.count());
            twist += off;
            heading += off;
            turnBack(off);
            starting = false;
        }
        double strength = 0, up = 0;
        int n = 0;
        for (double[] f : lately) { // only while stepping, not while standing and pointing around
            if (Math.abs(ms - f[0]) > 700) continue;
            strength += f[1]; up += f[2]; n++;
        }
        if (n > 0) field = new double[]{strength / n, up / n};
        lately.removeIf(f -> f[0] < ms);
        laps.step(heading, length, field, pocket);
        heights.add((float) floor);
        times.add(Math.max(ms, times.get(times.size() - 1)));
    }

    /** What a new walk heard before its first step was still in its own directions. */
    private void turnBack(double off) {
        float c = (float) Math.cos(off), s = (float) Math.sin(off);
        for (Echo e : kept) if (e.ms >= shift) { float x = e.x; e.x = x * c - e.y * s; e.y = x * s + e.y * c; }
        for (Reading e : readings) if (e.ms >= shift) { float x = e.x; e.x = x * c - e.y * s; e.y = x * s + e.y * c; }
        for (List<Heard> l : strengths.values()) for (Heard e : l) if (e.ms >= shift) { float x = e.x; e.x = x * c - e.y * s; e.y = x * s + e.y * c; }
    }

    /** Movement too gentle to feel as steps, heard as walls coming closer. */
    private void slide(long ms, float[] at, byte[] profile) {
        double v = glide.add(ms, at, profile);
        if (v < 0) return;
        double dt = Math.max(0, Math.min(1000, glide.at - glideAt)) / 1000.0;
        glideAt = glide.at;
        compare(v, dt);
        if (v == 0 || Math.abs(at[2]) > 0.45) { // stopped, or pointing up or down; bits of nothing must not add up to a step
            if (++idle > 1) {
                if (slid >= 0.15 && run > 1) slideStep(); // a single step
                slid = slidX = slidY = 0;
                run = 0;
            }
            return;
        }
        idle = 0;
        run++;
        if (Math.abs(glide.at - lastStep) < 1500 || glide.at <= times.get(times.size() - 1)) return;
        slid += v * dt;
        slidX += at[0]; slidY += at[1];
        if (slid >= 0.4 && run > 3) slideStep();
    }

    private void slideStep() {
        node(glide.at, Math.atan2(slidY, slidX), slid);
        slid = slidX = slidY = 0;
    }

    private final List<double[]> felt = new ArrayList<>(); // time and length of the latest steps
    private double stride = 1, heardAll, feltAll, heardNow;
    private long heardFrom;

    /** Steps are short indoors and people differ, so their length is learned from how far the walls say they went. */
    private void compare(double v, double dt) {
        if (v > 0) {
            if (heardNow == 0) heardFrom = glide.at;
            heardNow += v * dt;
            return;
        }
        if (heardNow == 0) return;
        double steps = 0, first = 0, last = 0, before = 0;
        int n = 0;
        for (double[] f : felt) {
            if (f[0] < heardFrom - 500 || f[0] > glide.at + 300) continue;
            if (n++ == 0) { first = f[0]; before = f[1]; }
            steps += f[1];
            last = f[0];
        }
        // at a brisk pace the walls slide by too quickly to judge
        if (n > 2 && (steps - before) / Math.max(1, last - first) * 1000 < 1) {
            heardAll += heardNow;
            feltAll += steps;
            stride = Math.max(0.6, Math.min(1.1, (heardAll + 0.6) / (feltAll + 0.6)));
            laps.stride(stride);
        }
        heardNow = 0;
    }

    private boolean moving(long ms) {
        if (ms - lastStep < 1000) return true;
        if (aim[0] * turnedFrom[0] + aim[1] * turnedFrom[1] + aim[2] * turnedFrom[2] < 0.96) lastTurnAt = ms;
        if (ms - lastTurnAt == 0) turnedFrom = aim;
        return ms - lastTurnAt < 1500;
    }

    private void echo(long ms, float[] at, float quiet, float up, byte[] profile) {
        if (profile.length != Sonar.BINS) return;
        pings++;
        slide(ms, at, profile);
        sound = soundLast = quiet;
        high = highLast = up;
        double[] far = echoes.pick(profile, moving(ms));
        if (far.length == 0) return;
        Echo e = new Echo();
        e.step = laps.count(); e.x = at[0]; e.y = at[1]; e.z = at[2]; e.pocket = pocket; e.ms = ms;
        e.far = new float[far.length / 2];
        e.loud = new float[e.far.length];
        for (int i = 0; i < e.far.length; i++) { e.far[i] = (float) far[i * 2]; e.loud[i] = (float) far[i * 2 + 1]; }
        kept.add(e);
    }

    private void magnetic(long ms, float[] at, double strength, double up, float hum) {
        lately.add(new double[]{ms, strength, up});
        if (lately.size() > 40) lately.remove(0);
        Reading r = new Reading();
        r.step = laps.count(); r.x = at[0]; r.y = at[1]; r.z = at[2]; r.pocket = pocket; r.ms = ms;
        r.strength = (float) strength;
        r.hum = hum;
        r.sound = pocket ? Float.NaN : sound; // cloth rubbing on the microphone says nothing about the place
        r.high = pocket ? Float.NaN : high;
        sound = high = Float.NaN;
        readings.add(r);
    }

    private void device(String[] p) {
        time(p[1]);
        String id = p[2] + p[3];
        Device d = devices.get(id);
        if (d == null) {
            d = new Device();
            d.kind = p[2]; d.address = p[3]; d.name = "";
            devices.put(id, d);
            strengths.put(id, new ArrayList<>());
        }
        int strength = Integer.parseInt(p[4]);
        if (!p[5].isEmpty()) d.name = p[5];
        d.last = strength;
        d.at = clock;
        d.best = Math.max(d.best, strength);
        List<Heard> list = strengths.get(id);
        Heard h = new Heard();
        h.step = laps.count(); h.x = aim[0]; h.y = aim[1]; h.z = aim[2]; h.strength = strength; h.pocket = pocket; h.ms = clock;
        list.add(h);
    }

    /** Finds the steps each thing was heard between. Movement heard as echoes is only known a moment later. */
    private void place() {
        int k = 0;
        for (Echo e : kept) { k = after(e.ms, k); e.step = k; e.part = part(e.ms, k); }
        k = 0;
        for (Reading e : readings) { k = after(e.ms, k); e.step = k; e.part = part(e.ms, k); }
        for (List<Heard> list : strengths.values()) {
            k = 0;
            for (Heard e : list) { k = after(e.ms, k); e.step = k; e.part = part(e.ms, k); }
        }
    }

    /** Where the person was at a moment, counted from the start of the whole map. */
    double[] where(long ms) {
        int k = after(ms, 0);
        double part = part(ms, k), a[] = laps.place(k), b[] = laps.place(k + 1);
        return new double[]{a[0] + (b[0] - a[0]) * part, a[1] + (b[1] - a[1]) * part};
    }

    private int after(long ms, int from) {
        while (from + 1 < times.size() && times.get(from + 1) <= ms) from++;
        return from;
    }

    private float part(long ms, int step) {
        if (step + 1 >= times.size()) return 0;
        double next = times.get(step + 1), gap = Math.min(1500, Math.max(1, next - times.get(step))); // stood still, then stepped
        return (float) Math.max(0, 1 - (next - ms) / gap);
    }

    /** Where the phone was, and in gave[3..5] where it pointed once drift is taken out. */
    private void put(int step, float part, float x, float y, float z, boolean inPocket, double[] gave) {
        double[] at = laps.place(step), then = laps.place(step + 1);
        double px = at[0] + (then[0] - at[0]) * part, py = at[1] + (then[1] - at[1]) * part;
        double off = laps.turned(step), c = Math.cos(off), s = Math.sin(off);
        gave[3] = x * c - y * s;
        gave[4] = x * s + y * c;
        gave[5] = z;
        double arm = inPocket ? 0 : ARM;
        gave[0] = px + gave[3] * arm;
        gave[1] = py + gave[4] * arm;
        gave[2] = heights.get(Math.min(step, heights.size() - 1)) + (inPocket ? POCKET : HAND + z * arm);
    }

    Picture picture(boolean everything) {
        Picture out = new Picture();
        place();
        out.steps = laps.count();
        out.laps = laps.matches.size() - (walks - 1);
        out.walks = walks;
        if (!readings.isEmpty()) {
            Reading r = readings.get(readings.size() - 1);
            out.strengthNow = r.strength;
            out.humNow = r.hum;
        }
        out.soundNow = soundLast;
        out.highNow = highLast;
        for (Device d : devices.values()) {
            if (d.kind.equals(Signals.CELL)) out.cellNow = d.last;
            else if (clock - d.at < (d.kind.equals(Signals.WIFI) ? 40000 : 10000)) {
                if (d.kind.equals(Signals.WIFI)) out.wifiNow++; else out.bluetoothNow++;
            }
        }
        out.pings = pings;
        out.echoes = kept.size();
        out.path = new float[(laps.count() + 1) * 3];
        for (int i = 0; i <= laps.count(); i++) {
            double[] p = laps.place(i);
            out.path[i * 3] = (float) p[0]; out.path[i * 3 + 1] = (float) p[1]; out.path[i * 3 + 2] = heights.get(i);
            if (i > 0) out.metres += Math.hypot(p[0] - laps.place(i - 1)[0], p[1] - laps.place(i - 1)[1]);
        }
        double[] me = new double[6];
        put(laps.count(), 0, aim[0], aim[1], aim[2], pocket, me);
        for (int i = 0; i < 6; i++) out.me[i] = (float) me[i];
        if (!everything) return out;
        out.magnetic = floorOf(r -> r.strength);
        out.sound = floorOf(r -> r.sound);
        out.high = floorOf(r -> r.high);
        out.hum = floorOf(r -> r.hum);
        out.walls = walls();
        double[] at = new double[6];
        for (Device d : devices.values()) {
            List<Heard> all = strengths.get(d.kind + d.address);
            Device copy = new Device();
            copy.kind = d.kind; copy.address = d.address; copy.name = d.name; copy.last = d.last; copy.best = d.best;
            copy.heard = new float[all.size() * 4];
            List<double[]> spots = new ArrayList<>();
            int i = 0;
            for (Heard h : all) {
                put(h.step, h.part, h.x, h.y, h.z, h.pocket, at);
                copy.heard[i++] = (float) at[0]; copy.heard[i++] = (float) at[1]; copy.heard[i++] = (float) at[2]; copy.heard[i++] = h.strength;
                spots.add(new double[]{at[0], at[1], h.strength});
                copy.height += at[2] / all.size();
            }
            if (chosen.equals(d.kind + d.address) && !d.kind.equals(Signals.CELL)) copy.place = Locate.find(spots);
            out.devices.add(copy);
        }
        out.signals = Signals.floor(out.devices, out.magnetic);
        out.devices.sort((a, b) -> b.best - a.best);
        return out;
    }

    /** One average for each quarter metre of floor. It takes more than one pass to look solid. */
    private float[] floorOf(java.util.function.Function<Reading, Float> what) {
        Map<Long, double[]> cells = new HashMap<>();
        double[] at = new double[6];
        double most = 1;
        for (Reading r : readings) {
            float v = what.apply(r);
            if (Float.isNaN(v)) continue;
            put(r.step, r.part, r.x, r.y, r.z, r.pocket, at);
            long i = Math.round(at[0] / FLOOR), j = Math.round(at[1] / FLOOR), k = Math.round((at[2] - HAND) / 1.5);
            double[] c = cells.computeIfAbsent((i + 4096) << 32 | (j + 4096) << 8 | k + 64, key -> new double[]{i * FLOOR, j * FLOOR, 0, 0, 0, 0, -99999});
            c[2] += at[2]; c[3] += v; c[4]++;
            if (r.ms - c[6] > 8000) c[5]++; // a separate visit
            c[6] = r.ms;
            most = Math.max(most, c[5]);
        }
        float[] out = new float[cells.size() * 5];
        double full = Math.min(4, most);
        int n = 0;
        for (double[] c : cells.values()) {
            out[n++] = (float) c[0]; out[n++] = (float) c[1]; out[n++] = (float) (c[2] / c[4]);
            out[n++] = (float) (c[3] / c[4]);
            out[n++] = (float) Math.min(1, c[5] / full);
        }
        return out;
    }

    /**
     * An echo says how far, but only roughly which way: the same wall is heard over a wide range of directions, loudest
     * straight on. So each echo is moved to the direction where its neighbours were loudest, and drawn there as a small
     * flat patch facing the phone. Patches that keep coming back turn solid. Ones the phone later hears past fade.
     */
    private float[] walls() {
        Grid dots = new Grid(CELL), empty = new Grid(CELL);
        double[][] from = new double[kept.size()][6];
        for (int i = 0; i < from.length; i++) { Echo e = kept.get(i); put(e.step, e.part, e.x, e.y, e.z, e.pocket, from[i]); }
        float[] share = share(from);
        for (int i = 0; i < from.length; i++) {
            Echo e = kept.get(i);
            for (int k = 0; k < e.far.length; k++) {
                double[] best = straighten(i, k, from);
                if (best[6] <= 0) continue;
                patch(best, dots, (float) best[6] * share[i]);
                if (k == 0) clear(best, empty, (float) best[6] * share[i]);
            }
        }
        List<float[]> list = new ArrayList<>();
        dots.each((x, y, z, v, key) -> {
            float solid = v / (v + empty.get(key) * 0.5f + SOFT);
            if (solid > SHOW) list.add(new float[]{(float) x, (float) y, (float) z, Math.min(1, (solid - SHOW) / (0.95f - SHOW) * 0.8f + 0.2f)});
        });
        float[] out = new float[list.size() * 4];
        for (int i = 0; i < list.size(); i++) System.arraycopy(list.get(i), 0, out, i * 4, 4);
        return out;
    }

    // settled by trying them on pretend rooms, see MapperTest
    private static final float SOFT = 3, SHOW = 0.45f;
    private static final double PEAK = 4, WIDE = Math.toRadians(45), PATCH = 0.2, FADE = 0.7;

    /** A place passed four times has four chances to answer, so an echo from only one of those passes counts for less. */
    private float[] share(double[][] from) {
        Map<Long, long[]> places = new HashMap<>(); // visits, last time
        long[] keys = new long[from.length];
        for (int i = 0; i < from.length; i++) {
            keys[i] = Math.round(from[i][0] / 1.5) << 40 ^ (Math.round(from[i][1] / 1.5) & 0xfffff) << 20 ^ Math.round(from[i][2] / 2) & 0xfffff;
            long[] v = places.computeIfAbsent(keys[i], k -> new long[]{0, -99999});
            if (kept.get(i).ms - v[1] > 15000) v[0]++;
            v[1] = kept.get(i).ms;
        }
        float[] share = new float[from.length];
        for (int i = 0; i < share.length; i++) share[i] = (float) Math.pow(places.get(keys[i])[0], -FADE);
        return share;
    }

    /** x, y, z of the spot, the direction to it, and how sure: where this echo was loudest, going by the ones around it. */
    private double[] straighten(int i, int k, double[][] from) {
        Echo e = kept.get(i);
        double far = e.far[k], dx = from[i][3], dy = from[i][4], dz = from[i][5];
        List<int[]> near = new ArrayList<>();
        for (int side = -1; side < 2; side += 2) {
            for (int j = side < 0 ? i : i + 1; j >= 0 && j < from.length && Math.abs(j - i) < 330; j += side) {
                Echo o = kept.get(j);
                if (Math.abs(o.step - e.step) > 1) break;
                for (int m = 0; m < o.far.length; m++) if (Math.abs(o.far[m] - far) < 0.3) near.add(new int[]{j, m});
            }
        }
        double[] out = new double[7];
        double cos = Math.cos(WIDE), widest = 0;
        for (int round = 0; round < 6; round++) {
            double most = 0;
            for (int[] n : near) {
                double[] f = from[n[0]];
                if (dx * f[3] + dy * f[4] + dz * f[5] > cos) most = Math.max(most, kept.get(n[0]).loud[n[1]]);
            }
            double sum = 0;
            java.util.Arrays.fill(out, 0);
            widest = 0;
            for (int[] n : near) {
                double[] f = from[n[0]];
                double c = dx * f[3] + dy * f[4] + dz * f[5];
                if (c < cos) continue;
                widest = Math.max(widest, Math.acos(Math.min(1, c)));
                double w = Math.pow(kept.get(n[0]).loud[n[1]] / most, PEAK);
                sum += w;
                for (int q = 0; q < 6; q++) out[q] += w * f[q];
                out[6] += w * kept.get(n[0]).far[n[1]];
            }
            if (sum == 0) return new double[7];
            double l = Math.sqrt(out[3] * out[3] + out[4] * out[4] + out[5] * out[5]);
            for (int q = 0; q < 3; q++) out[q] /= sum;
            out[6] /= sum;
            dx = out[3] / l; dy = out[4] / l; dz = out[5] / l;
        }
        double r = out[6];
        return new double[]{out[0] + dx * r, out[1] + dy * r, out[2] + dz * r, dx, dy, dz,
                (widest > Math.toRadians(20) ? 1 : 0.35) * (k == 0 ? 1 : 0.6), r};
    }

    private static void patch(double[] b, Grid dots, float sure) {
        double dx = b[3], dy = b[4], dz = b[5], flat = Math.hypot(dx, dy);
        double ux = flat > 0.1 ? -dy / flat : 1, uy = flat > 0.1 ? dx / flat : 0;
        double vx = -dz * uy, vy = dz * ux, vz = dx * uy - dy * ux;
        for (double p = -PATCH; p <= PATCH + 0.01; p += CELL) {
            for (double q = -PATCH; q <= PATCH + 0.01; q += CELL) {
                double off = (p * p + q * q) / (PATCH * PATCH);
                if (off < 1.3) dots.add(dots.key(b[0] + p * ux + q * vx, b[1] + p * uy + q * vy, b[2] + q * vz), sure * (float) Math.exp(-off));
            }
        }
    }

    /** Nothing answered before the first echo, so the space on the way there is probably empty. */
    private static void clear(double[] b, Grid empty, float sure) {
        for (double r = 0.35; r < b[7] - 0.2; r += CELL) empty.add(empty.key(b[0] - r * b[3], b[1] - r * b[4], b[2] - r * b[5]), sure);
    }
}
