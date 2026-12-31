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
        float[] shape = {};      // the same, for what the camera saw
        double cell = CELL;      // how far apart the camera's spots are
        float[] ground = {};     // x, y, z of the floor it saw
        float[] taps = {};       // x, y, z of walls the phone was tapped on
        Room room = new Room();  // the walls as lines
        float[] magnetic = {};   // x, y, z, average, how solid
        float[] sound = {};
        float[] high = {};       // the part of it above 18,000 Hz
        float[] hum = {};        // how fast the magnetic field flickers
        float[] light = {};
        Map<String, float[]> signals = new HashMap<>(); // by kind: x, y, z, strength 0 to 1 or dBm, how solid
        float[] path = {};       // x, y, z for each step
        boolean[] leapt = {};    // for each of those, true if it was got to without walking from the one before
        float[] me = {0, 0, 1.2f, 1, 0, 0}; // where the phone is and where it points
        List<Device> devices = new ArrayList<>();
        List<Named> names = new ArrayList<>();
        List<Dot> changes = new ArrayList<>(); // noticed while standing, where that was
        float[] stay;            // x, y, z and typical error of the phone that stayed put, once it can be told
        float apart = Float.NaN, stayMagnetic = Float.NaN, staySound = Float.NaN; // metres to it, and what it last read
        int steps, laps, pings, echoes, walks;
        boolean seeing; // the camera knows where the phone is
        int unread;     // lines of the file that could not be read
        boolean newer;  // made by a later version than this one
        float strengthNow, humNow, soundNow, highNow, cellNow; // for the list on screen while walking
        int wifiNow, bluetoothNow;
        double metres;
        String facts = ""; // how the last walk went, in plain figures

        /** One coloured layer of floor: x, y, z, value, how solid. */
        float[] layer(String name) {
            switch (name) {
                case MAGNETIC: return magnetic;
                case HUM: return hum;
                case SOUND: return sound;
                case HIGH: return high;
                case LIGHT: return light;
                default: return signals.getOrDefault(name, new float[0]);
            }
        }

        /** Takes over the slow parts from the last full picture. */
        void borrow(Picture full) {
            room = full.room; cell = full.cell; walls = full.walls; shape = full.shape; ground = full.ground; magnetic = full.magnetic; sound = full.sound; high = full.high; hum = full.hum; light = full.light;
            signals = full.signals; devices = full.devices; names = full.names; stay = full.stay;
        }
    }

    /** Where something was noticed to change, or you marked that it did. */
    static final class Dot {
        final float x, y, z;
        final long moment; // wall clock; the readings around it are kept under this
        final String text;
        Dot(float x, float y, float z, long moment, String text) {
            this.x = x; this.y = y; this.z = z; this.moment = moment; this.text = text;
        }
    }

    /** A spot someone has named. */
    static final class Named {
        static final float NEAR = 0.6f;
        final float x, y, z;
        final String text;
        Named(float x, float y, float z, String text) { this.x = x; this.y = y; this.z = z; this.text = text; }
    }

    static final String MAGNETIC = "Magnetic field", HUM = "Electric hum", SOUND = "Sound", HIGH = "Sound too high to hear", LIGHT = "Light";

    static final class Device {
        String kind, address, name;
        int last, best = -200;
        long at; // when it was last heard
        float[] heard = {}; // x, y, z, strength
        double[] place;     // x, y, give or take, or null
        double height;
    }

    /** Something noticed somewhere: at which step, how far on to the next, and which way the phone pointed. */
    private static class Spot {
        int step; float part, x, y, z; boolean pocket; long ms;
        boolean seen; float ox, oy, oz; // where the camera says the phone was, from that step
    }
    private static final class Echo extends Spot { float[] far, loud; }
    private static final class Noticed extends Spot { long moment; String text; }
    private static final class Reading extends Spot { float strength, sound, high, hum, light; }
    private static final class Heard extends Spot { int strength; }
    /** A whole ping, kept when the camera knows just where it was heard. */
    private static final class Chirped extends Spot { float[] loud; }
    /** What the camera saw of the room: x, y, z from that step for each point. */
    private static final class Glimpse { int step, walk; float[] at; long ms; }

    private final List<Noticed> noticed = new ArrayList<>();
    final Laps laps = new Laps();
    private final java.util.Set<Integer> leaps = new java.util.HashSet<>(); // steps nobody took: back to a start, or over to another walk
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
    private double pressureSaid, eyeZero = Double.NaN; // the last height from air pressure, and the camera's height for floor 0
    private boolean lifted; // a lift was ridden, so air pressure says which floor this is
    static final int SETTLING = 4; // footsteps into a walk before a change of height can be a change of floor
    private int footed; // footsteps felt so far in this walk
    private long footAt = -99999;
    private double lastZ = Double.NaN; // the camera's height a moment ago
    private boolean walked; // this walk has moved
    private double[] field;
    private int pings, walks = 1;
    private boolean pocket, starting;
    private float sound = Float.NaN, high = Float.NaN, light = Float.NaN, soundLast, highLast;
    private float[] aim = {1, 0, 0};
    private long lastStep = -9999, clock, shift, lastTurnAt;
    private float[] turnedFrom = {1, 0, 0};
    Consumer<String> log = line -> { };
    String chosen = ""; // the device to work out a place for

    Mapper() {
        heights.add(0f);
        laps.radio = this::unlike;
    }

    private static final int NEARBY = 8, SHARED = 4; // steps either side that count as one place, and signals both need
    private static final int VARIES = 12; // dB; a signal that never changes by this much is carried along, or too far off to tell places apart

    /**
     * How unlike the signals around two steps were. The average difference is taken off first, since a body
     * or a pocket between the phone and everything dims them all alike.
     */
    double unlike(int a, int b) {
        List<Double> gaps = new ArrayList<>();
        for (List<Heard> list : strengths.values()) {
            int least = 0, most = -200;
            double first = 0, second = 0;
            int m = 0, n = 0;
            for (Heard h : list) {
                least = Math.min(least, h.strength);
                most = Math.max(most, h.strength);
                if (Math.abs(h.step - a) <= NEARBY) { first += h.strength; m++; }
                if (Math.abs(h.step - b) <= NEARBY) { second += h.strength; n++; }
            }
            if (m > 0 && n > 0 && most - least >= VARIES) gaps.add(first / m - second / n);
        }
        if (gaps.size() < SHARED) return Double.NaN;
        double mean = 0, off = 0;
        for (double g : gaps) mean += g / gaps.size();
        for (double g : gaps) off += Math.abs(g - mean) / gaps.size();
        return off;
    }

    static String step(long ms, double heading, double length) { return String.format(Locale.US, "S\t%d\t%.4f\t%.3f", ms, heading, length); }
    static String floor(long ms, double z) { return floor(ms, z, false); }
    /** lift: one has been ridden on this walk, so the camera's idea of height is no longer worth anything. */
    static String floor(long ms, double z, boolean lift) { return String.format(Locale.US, "Z\t%d\t%.2f%s", ms, z, lift ? "\tL" : ""); }
    static String pocket(long ms, boolean in) { return "P\t" + ms + "\t" + (in ? 1 : 0); }
    static String again() { return "W"; }

    /** Which way of writing map files this is. A file without the line is from before it was numbered. */
    static final int FORMAT = 1;

    /** Says which format the lines after it are in, and which version of the app wrote them. */
    static String header(String app) { return "H\t" + FORMAT + "\t" + app.replaceAll("[\\t\\r\\n]+", " "); }
    /** A name someone gave a spot. An empty one takes the name there away. */
    static String name(double x, double y, double z, String name) {
        return String.format(Locale.US, "N\t%.3f\t%.3f\t%.3f\t%s", x, y, z, name.replaceAll("[\\t\\r\\n]+", " ").trim());
    }
    /** How far the other phone, left in one place, was at this moment. */
    static String apart(long ms, double metres) { return String.format(Locale.US, "R\t%d\t%.2f", ms, metres); }
    /** The same, judged by Wi-Fi: rough, so it only helps find that phone and never moves the path. */
    static String roughly(long ms, double metres) { return String.format(Locale.US, "F\t%d\t%.2f", ms, metres); }
    /** What that phone was reading where it lay. */
    static String stayed(long ms, double magnetic, double sound) { return String.format(Locale.US, "Q\t%d\t%.1f\t%.1f", ms, magnetic, sound); }
    /** What follows is another map of the same place, which began here and turned this way. */
    static String join(double x, double y, double turn) { return String.format(Locale.US, "J\t%.3f\t%.3f\t%.4f", x, y, turn); }
    static String ping(long ms, float[] aim, double quiet, double high, byte[] profile) { return ping(ms, aim, quiet, high, profile, null); }
    static String ping(long ms, float[] aim, double quiet, double high, byte[] profile, byte[] other) {
        return String.format(Locale.US, "E\t%d\t%.3f\t%.3f\t%.3f\t%.1f\t%.1f\t%s", ms, aim[0], aim[1], aim[2], quiet, high, Base64.getEncoder().encodeToString(profile))
                + (other == null ? "" : "\t" + Base64.getEncoder().encodeToString(other));
    }
    static String magnet(long ms, float[] aim, double strength, double up, double hum) {
        return String.format(Locale.US, "M\t%d\t%.3f\t%.3f\t%.3f\t%.2f\t%.2f\t%.3f", ms, aim[0], aim[1], aim[2], strength, up, hum);
    }
    /** side is which way the level part of the field points, in the same directions as aim. Kept, and not yet drawn from. */
    static String magnet(long ms, float[] aim, double strength, double up, double hum, double side) {
        return magnet(ms, aim, strength, up, hum) + String.format(Locale.US, "\t%.3f", side);
    }
    static String device(long ms, String kind, String address, int strength, String name) {
        return "D\t" + ms + "\t" + kind + "\t" + address + "\t" + strength + "\t" + (name == null ? "" : name.replaceAll("[\\t\\r\\n]", " "));
    }

    static String camera(long ms, float x, float y, float z) { return String.format(Locale.US, "C\t%d\t%.3f\t%.3f\t%.3f", ms, x, y, z); }
    /** Whole centimetres are plenty for the shape of a room. */
    static String shape(long ms, float[] points) {
        StringBuilder b = new StringBuilder("G\t").append(ms).append('\t');
        for (int i = 0; i < points.length; i++) b.append(i == 0 ? "" : " ").append(Math.round(points[i] * 100));
        return b.toString();
    }

    /** The phone's other readings, as name=value, the ones that have changed since they were last written. */
    static String values(long ms, String pairs) { return "V\t" + ms + "\t" + pairs; }

    /** Something changed, or was marked, at this moment. */
    static String change(long ms, long moment, String text) {
        return "K\t" + ms + "\t" + moment + "\t" + text.replace("\t", " ").replace("\r", "").replace("\n", "\\n");
    }

    /** Things that changed together share a moment, and so a dot. */
    private void noticed(long ms, long moment, String text) {
        for (int i = noticed.size() - 1; i >= 0; i--) {
            Noticed n = noticed.get(i);
            if (moment != 0 && n.moment == moment) { n.text += "\n+ " + text; return; }
        }
        Noticed n = new Noticed();
        note(n, ms, aim);
        n.moment = moment;
        n.text = text;
        noticed.add(n);
    }

    private void values(String[] p) {
        for (int i = 2; i < p.length; i++) if (p[i].startsWith(LIGHT + "=")) light = Float.parseFloat(p[i].substring(LIGHT.length() + 1));
    }

    private int unread; // lines that could not be made sense of
    private boolean newer; // some of it was written in a later format than this app knows

    int unread() { return unread; }

    /** Broken or unknown lines are skipped, so a cut-off file still opens. They are counted. */
    void line(String line) {
        if (line.isEmpty()) return;
        String[] p = line.split("\t", -1);
        try {
            switch (p[0]) {
                case "S": {
                    long at = time(p[1]);
                    footfalls.add(at);
                    footed++;
                    footAt = at;
                    stepped(at, Double.parseDouble(p[2]), Double.parseDouble(p[3]));
                    break;
                }
                case "Z": pressed(time(p[1]), Double.parseDouble(p[2]), p.length > 3 && p[3].equals("L")); break;
                case "P": pocket = p[2].equals("1"); glide = new Glide(); echoes = new Echoes(); time(p[1]); field = null; lately.clear(); break;
                case "W": restart(p); break;
                case "J": joined(Double.parseDouble(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3])); break;
                case "E": echo(time(p[1]), aim(p), Float.parseFloat(p[5]), Float.parseFloat(p[6]), Base64.getDecoder().decode(p[7]),
                        p.length > 8 ? Base64.getDecoder().decode(p[8]) : null); break;
                case "M": magnetic(time(p[1]), aim(p), Double.parseDouble(p[5]), Double.parseDouble(p[6]), Float.parseFloat(p[7])); break;
                case "D": device(p); break;
                case "R": ranged(time(p[1]), Float.parseFloat(p[2])); break;
                case "F": rangedRoughly(time(p[1]), Float.parseFloat(p[2])); break;
                case "Q": stayMagnetic = Float.parseFloat(p[2]); staySound = Float.parseFloat(p[3]); time(p[1]); break;
                case "N": named(Float.parseFloat(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3]), p[4]); break;
                case "C": seen(time(p[1]), Double.parseDouble(p[2]), Double.parseDouble(p[3]), Double.parseDouble(p[4])); break;
                case "G": glimpse(time(p[1]), p[2]); break;
                case "A": shaken(p); break;
                case "V": time(p[1]); values(p); break;
                case "K": noticed(time(p[1]), Long.parseLong(p[2]), p[3].replace("\\n", "\n")); break;
                case "B": // the camera being lost and found, or Android changing its mind about the phone's own magnetism
                    if (p.length > 3 && p[2].equals("lost") && Math.abs(Double.parseDouble(p[3])) >= 8) laps.bend();
                    break;
                case "I": return; // which phone it was and how it did, for reading by eye
                case "H": newer |= Integer.parseInt(p[1]) > FORMAT; return;
                default: unread++; return;
            }
        } catch (IllegalArgumentException | ArrayIndexOutOfBoundsException e) {
            unread++;
            return;
        }
        log.accept(line);
    }

    private static final class Ranged extends Spot { float metres; int walk; }
    private final List<Ranged> ranges = new ArrayList<>();
    private final List<Ranged> loose = new ArrayList<>(); // the same by Wi-Fi
    private float stayMagnetic = Float.NaN, staySound = Float.NaN;

    private void ranged(long ms, float metres) {
        Ranged r = new Ranged();
        note(r, ms, aim);
        r.metres = metres;
        r.walk = walks;
        ranges.add(r);
        if (ranges.size() % 6 != 0) return;
        place(ranges); // every few, the path is pulled to agree with them
        laps.ranges(fromStay());
    }

    private void rangedRoughly(long ms, float metres) {
        Ranged r = new Ranged();
        note(r, ms, aim);
        r.metres = metres;
        r.walk = walks;
        loose.add(r);
    }

    /** Each distance as the path's side of it needs it: after which step, on from there, metres, walk. */
    private List<double[]> fromStay() {
        List<double[]> list = new ArrayList<>();
        double[] at = new double[6];
        for (Ranged r : ranges) {
            put(r, at);
            double[] from = laps.place(r.step);
            list.add(new double[]{r.step, at[0] - from[0], at[1] - from[1], r.metres, r.walk});
        }
        return list;
    }

    /** Where the latest phone that stayed put seems to be: x, y, z, typical error, or null. Chirps say it best. */
    private float[] stay() {
        int chirp = ranges.isEmpty() ? -1 : ranges.get(ranges.size() - 1).walk;
        int wifi = loose.isEmpty() ? -1 : loose.get(loose.size() - 1).walk;
        float[] found = chirp >= 0 && chirp >= wifi ? stay(ranges, chirp, 1) : null;
        return found != null || wifi < 0 || wifi < chirp ? found : stay(loose, wifi, 4);
    }

    private float[] stay(List<Ranged> all, int walk, double rough) {
        List<double[]> from = new ArrayList<>();
        double[] at = new double[6];
        double height = 0;
        for (Ranged r : all) {
            if (r.walk != walk) continue;
            put(r, at);
            height += at[2];
            from.add(new double[]{at[0], at[1], r.metres});
        }
        double[] found = Ranging.locate(from, rough);
        return found == null ? null : new float[]{(float) found[0], (float) found[1], (float) (height / from.size()), (float) found[2]};
    }

    private final List<Named> names = new ArrayList<>();

    private void named(float x, float y, float z, String text) {
        names.removeIf(n -> Math.hypot(n.x - x, n.y - y) < Named.NEAR && Math.abs(n.z - z) < 1.5f);
        if (!text.isEmpty()) names.add(new Named(x, y, z, text));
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

    /** Where each joined map began: x, y, turn, step, and the direction of its first step. The first is this map itself. */
    private final List<double[]> starts = new ArrayList<>();

    private void restart(String[] p) {
        if (laps.count() == 0) return;
        double[] start = starts.get(0);
        if (p.length > 2) for (double[] s : starts) if (Math.hypot(s[0] - Double.parseDouble(p[1]), s[1] - Double.parseDouble(p[2])) < 0.01) start = s;
        firstHeading = start[4];
        laps.again((int) start[3]);
        bySight = bySteps = 0;
        laps.missed = 0;
        leaps.add(laps.count());
        fresh();
        light = Float.NaN;
        starting = true;
    }

    private void joined(double x, double y, double turn) {
        if (laps.count() == 0) return;
        laps.jump(x, y);
        leaps.add(laps.count());
        fresh();
        twist = turn - laps.turned(laps.count());
        starts.add(new double[]{x, y, turn, laps.count(), Double.NaN});
    }

    private void fresh() {
        heights.add(0f);
        times.add(clock + 60000);
        twist = 0;
        glide = new Glide();
        echoes = new Echoes();
        slid = slidX = slidY = 0;
        eye.clear(); // a new walk is a new start for the camera too
        eyeKnown = false;
        aheadX = aheadY = 0;
        recent.clear();
        floor = 0;
        pressureSaid = 0;
        lifted = false;
        eyeZero = Double.NaN;
        walked = false;
        footed = 0;
        lastZ = Double.NaN;
        shift = clock + 60000;
        walks++;
        began.add(shift);
        pace.clear();
        pocket = false;
        field = null;
        lately.clear();
    }

    // the camera's own idea of where the phone is, before any turning to fit an older walk
    private final List<double[]> eye = new ArrayList<>(); // time, x, y, z of the last few seconds
    private final List<Glimpse> glimpses = new ArrayList<>();
    private final List<Chirped> chirps = new ArrayList<>();
    private double eyeX, eyeY; // where the last step ended, as the camera would put it
    private long eyeAt = -99999;
    private boolean eyeKnown;
    private final List<double[]> pace = new ArrayList<>(); // the camera's last moments, to tell when it is guessing
    private final List<Double> eyeFirst = new ArrayList<>(); // how high the camera called the first thing it saw, each time it found its place
    private final List<Long> began = new ArrayList<>(java.util.Collections.singletonList(Long.MIN_VALUE)); // when each time was

    private boolean seeing(long ms) { return eyeKnown && ms - eyeAt < 1000; }

    /** Air pressure says the floor changed. It also moves when the phone is squeezed or warms, so the camera outranks it. */
    private void pressed(long ms, double z, boolean lift) {
        lifted |= lift;
        // in a lift the camera moves along with the walls, and afterwards it has been seen to climb on its own
        if (lifted) floor = z;
        else if (!seeing(ms)) floor += z - pressureSaid;
        pressureSaid = z;
    }

    private void seen(long ms, double x, double y, double z) {
        if (!eyeKnown) { eyeKnown = true; eyeX = x; eyeY = y; }
        if (!pace.isEmpty() && ms - pace.get(pace.size() - 1)[0] > 700) { // it was lost, and its heights start over
            pace.clear();
            began.add(ms);
            eyeZero = Double.NaN;
            if (Math.hypot(x - eyeX, y - eyeY) > 1.5) { eyeX = x; eyeY = y; eye.clear(); }
        }
        pace.add(new double[]{ms, x, y});
        while (ms - pace.get(0)[0] > Breaks.RECENT) pace.remove(0);
        if (Breaks.guessing(pace, pace.size() - 1)) {
            eyeX = x; eyeY = y; eyeAt = -99999;
            eye.clear();
            eyeZero = Double.NaN;
            return;
        }
        while (eyeFirst.size() < began.size()) eyeFirst.add(Double.NaN);
        if (Double.isNaN(eyeFirst.get(began.size() - 1))) eyeFirst.set(began.size() - 1, z);
        eyeAt = ms;
        if (Double.isNaN(eyeZero)) {
            if (!walked) floor = 0; // walls seen by the camera stand on 0, so the walk starts there too
            eyeZero = z - floor;
        }
        // a floor is only climbed on foot: height that comes without steps is the phone being picked up or put down
        boolean afoot = footed >= SETTLING && ms - footAt < 3000;
        if (!afoot && !Double.isNaN(lastZ) && Math.abs(z - lastZ) < 0.5) eyeZero += z - lastZ;
        lastZ = z;
        if (Math.abs(z - eyeZero - floor) > 1) { // stairs, not just an arm going up and down
            if (lifted) eyeZero = z - floor; // the camera is put right
            else floor = z - eyeZero;
        }
        eye.add(new double[]{ms, x, y, z});
        if (eye.size() > 60) eye.remove(0);
        double dx = x - eyeX, dy = y - eyeY, length = Math.hypot(dx, dy);
        if (length < 0.25) return;
        eyeX = x; eyeY = y;
        lastStep = ms;
        slid = slidX = slidY = 0;
        camera = true;
        node(ms, Math.atan2(dy, dx) + twist, length);
        camera = false;
    }

    private boolean camera;
    private double bySight, bySteps; // metres of the last walk that the camera measured, and that it didn't

    private double[] eyeWas(long ms) {
        double[] best = null;
        for (double[] e : eye) if (best == null || Math.abs(e[0] - ms) < Math.abs(best[0] - ms)) best = e;
        return best == null || Math.abs(best[0] - ms) > 400 ? null : best;
    }

    private void glimpse(long ms, String points) {
        if (!eyeKnown) return;
        String[] p = points.split(" ");
        Glimpse g = new Glimpse();
        g.step = laps.count();
        g.walk = walks;
        g.ms = ms;
        g.at = new float[p.length / 3 * 3];
        double c = Math.cos(twist), s = Math.sin(twist);
        for (int i = 0; i < g.at.length; i += 3) {
            double x = Integer.parseInt(p[i]) / 100.0 - eyeX, y = Integer.parseInt(p[i + 1]) / 100.0 - eyeY;
            g.at[i] = (float) (x * c - y * s);
            g.at[i + 1] = (float) (x * s + y * c);
            g.at[i + 2] = Integer.parseInt(p[i + 2]) / 100f;
        }
        glimpses.add(g);
    }

    /** How high the camera's zero is above the floor: the floor is the flat thing low down that it sees most of. */
    private double eyeBase(int walk, double before) {
        double eyeFirstZ = walk < eyeFirst.size() ? eyeFirst.get(walk) : Double.NaN;
        int[] at = new int[200];
        int all = 0;
        for (Glimpse g : glimpses) {
            if (walkOf(g.ms) != walk) continue;
            for (int i = 2; i < g.at.length; i += 3) {
                int k = (int) Math.floor((g.at[i] - eyeFirstZ) * 20) + 60; // 5 cm a step, down to 3 metres below
                if (k >= 0 && k < at.length) { at[k]++; all++; }
            }
            if (all > 20000) break; // the first floor is the one to measure from
        }
        if (all < 200 && !Double.isNaN(before)) return before;
        if (all < 200) return Double.isNaN(eyeFirstZ) ? 0 : HAND - eyeFirstZ;
        int best = 0, most = 0;
        for (int k = 1; k < 60 - 10; k++) { // anything half a metre or more below the hand
            int here = at[k - 1] + at[k] + at[k + 1];
            if (here > most) { most = here; best = k; }
        }
        return Math.max(0.5, Math.min(2.2, (60 - best - 0.5) / 20.0)) - eyeFirstZ;
    }

    private void note(Spot s, long ms, float[] at) {
        s.step = laps.count(); s.x = at[0]; s.y = at[1]; s.z = at[2]; s.pocket = pocket; s.ms = ms;
        double[] e = pocket ? null : eyeWas(ms);
        if (e == null) return;
        double x = e[1] - eyeX, y = e[2] - eyeY, c = Math.cos(twist), q = Math.sin(twist);
        s.seen = true;
        s.ox = (float) (x * c - y * q);
        s.oy = (float) (x * q + y * c);
        s.oz = (float) e[3];
    }

    // Where the phone points isn't quite where the person is going. While the camera can tell both, the difference
    // is learned, so that steps still aim right when the camera loses its place.
    private double aheadX, aheadY;

    private void learnAhead(long ms, double heading) {
        double[] from = null, to = null;
        for (double[] e : eye) {
            if (e[0] < ms - 1500 || e[0] > ms + 300) continue;
            if (from == null) from = e;
            to = e;
        }
        if (from == null || to[0] - from[0] < 700) return;
        double dx = to[1] - from[1], dy = to[2] - from[2];
        if (Math.hypot(dx, dy) < 0.5) return; // hardly moved, so there is no direction to it
        double off = Math.atan2(dy, dx) - heading;
        aheadX += (Math.cos(off) - aheadX) * 0.2;
        aheadY += (Math.sin(off) - aheadY) * 0.2;
    }

    /** Only when the steps have agreed lately. A phone being waved about says nothing. */
    private double ahead() { return Math.hypot(aheadX, aheadY) > 0.6 ? Math.atan2(aheadY, aheadX) : 0; }

    private void stepped(long ms, double heading, double length) {
        if (seeing(ms)) { learnAhead(ms, heading); return; } // the camera already knows
        heading += ahead();
        eyeX += Math.cos(heading) * length * stride; // so that it can pick up again later
        eyeY += Math.sin(heading) * length * stride;
        lastStep = ms;
        slid = slidX = slidY = 0; // a felt step already covers it
        felt.add(new double[]{ms, length});
        if (felt.size() > 40) felt.remove(0);
        node(ms, heading + twist, length * stride);
        laps.guessed(length);
    }

    private void node(long ms, double heading, double length) {
        if (starts.isEmpty()) starts.add(new double[]{0, 0, 0, 0, heading});
        double[] last = starts.get(starts.size() - 1);
        if (Double.isNaN(last[4])) last[4] = heading + laps.turned(laps.count());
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
        if (camera) { bySight += length; laps.sure(heading, length, field); }
        else { bySteps += length; laps.step(heading, length, field, pocket); }
        walked = true;
        heights.add((float) floor);
        times.add(Math.max(ms, times.get(times.size() - 1)));
    }

    /** What a new walk heard before its first step was still in its own directions. */
    private void turnBack(double off) {
        float c = (float) Math.cos(off), s = (float) Math.sin(off);
        for (Echo e : kept) turnBack(e, c, s);
        for (Reading e : readings) turnBack(e, c, s);
        for (Chirped e : chirps) turnBack(e, c, s);
        for (Ranged e : ranges) turnBack(e, c, s);
        for (Ranged e : loose) turnBack(e, c, s);
        for (Spot e : knocks) turnBack(e, c, s);
        for (List<Heard> l : strengths.values()) for (Heard e : l) turnBack(e, c, s);
        for (Glimpse g : glimpses) {
            if (g.ms < shift) continue;
            for (int i = 0; i < g.at.length; i += 3) { float x = g.at[i], y = g.at[i + 1]; g.at[i] = x * c - y * s; g.at[i + 1] = x * s + y * c; }
        }
    }

    private void turnBack(Spot e, float c, float s) {
        if (e.ms < shift) return;
        float x = e.x, ox = e.ox;
        e.x = x * c - e.y * s; e.y = x * s + e.y * c;
        e.ox = ox * c - e.oy * s; e.oy = ox * s + e.oy * c;
    }

    /** Movement too gentle to feel as steps, heard as walls coming closer. */
    private void slide(long ms, float[] at, byte[] profile) {
        double v = glide.add(ms, at, profile);
        if (v < 0) return;
        double dt = Math.max(0, Math.min(1000, glide.at - glideAt)) / 1000.0;
        glideAt = glide.at;
        // echoes that move while the phone lies dead still are someone else moving
        if (seeing(ms) || resting(glide.at)) { slid = slidX = slidY = heardNow = 0; run = 0; return; }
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
        if (seeing(ms) || Math.abs(glide.at - lastStep) < 1500 || glide.at <= times.get(times.size() - 1)) return;
        slid += v * dt;
        slidX += at[0]; slidY += at[1];
        if (slid >= 0.4 && run > 3) slideStep();
    }

    private void slideStep() {
        double raw = Math.atan2(slidY, slidX) - twist;
        eyeX += Math.cos(raw) * slid;
        eyeY += Math.sin(raw) * slid;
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

    // Tapping the phone on a wall marks it for certain. It is a knock in the microphone and a jolt at the same moment.
    private final List<Spot> knocks = new ArrayList<>();
    private final List<Long> jolts = new ArrayList<>();
    private final List<Long> footfalls = new ArrayList<>(); // a footfall is a knock and a jolt too
    private final List<Float> hush = new ArrayList<>(); // how loud the last few seconds were
    private int[] shook;

    private void knock(long ms, float[] at, float quiet) {
        List<Float> sorted = new ArrayList<>(hush);
        java.util.Collections.sort(sorted);
        boolean loud = sorted.size() > 11 && quiet - sorted.get(sorted.size() / 2) > 13;
        hush.add(quiet);
        if (hush.size() > 30) hush.remove(0);
        if (!loud || pocket || !knocks.isEmpty() && ms - knocks.get(knocks.size() - 1).ms < 900) return;
        Spot s = new Spot();
        note(s, ms, at);
        knocks.add(s);
    }

    private final List<long[]> recent = new ArrayList<>(); // the last few seconds of shaking: time, then each way

    /** True when the phone was lying dead still about then. A hand is never that steady. */
    boolean resting(long ms) {
        long[] low = {0, Long.MAX_VALUE, Long.MAX_VALUE, Long.MAX_VALUE}, high = {0, Long.MIN_VALUE, Long.MIN_VALUE, Long.MIN_VALUE};
        int n = 0;
        for (long[] s : recent) {
            if (s[0] < ms - 1500 || s[0] > ms + 1000) continue;
            n++;
            for (int i = 1; i < 4; i++) { low[i] = Math.min(low[i], s[i]); high[i] = Math.max(high[i], s[i]); }
        }
        if (n < 30) return false;
        for (int i = 1; i < 4; i++) if (high[i] - low[i] > 8) return false; // fiftieths of a m/s²
        return true;
    }

    private void shaken(String[] p) {
        long from = Long.parseLong(p[1]) + shift;
        for (String one : p[2].split(",")) {
            String[] v = one.split(" ");
            if (v.length != 4) continue;
            int[] now = {Integer.parseInt(v[0]), Integer.parseInt(v[1]), Integer.parseInt(v[2])};
            if (shook != null && Math.abs(now[0] - shook[0]) + Math.abs(now[1] - shook[1]) + Math.abs(now[2] - shook[2]) > 125) jolts.add(from + Integer.parseInt(v[3]));
            shook = now;
            recent.add(new long[]{from + Integer.parseInt(v[3]), now[0], now[1], now[2]});
            if (recent.size() > 120) recent.remove(0);
        }
    }

    private float[] taps() {
        List<float[]> list = new ArrayList<>();
        double[] at = new double[6];
        for (Spot s : knocks) {
            boolean jolted = false;
            for (long j : jolts) jolted |= j > s.ms - 450 && j < s.ms + 350;
            if (!jolted) continue; // only a loud noise somewhere
            boolean walking = false;
            for (long t : footfalls) walking |= Math.abs(t - s.ms) < 700;
            if (walking) continue;
            put(s, at);
            list.add(new float[]{(float) (at[0] + at[3] * Overlay.TIP), (float) (at[1] + at[4] * Overlay.TIP), (float) at[2]});
        }
        float[] out = new float[list.size() * 3];
        for (int i = 0; i < list.size(); i++) System.arraycopy(list.get(i), 0, out, i * 3, 3);
        return out;
    }

    private void echo(long ms, float[] at, float quiet, float up, byte[] profile, byte[] other) {
        if (profile.length != Sonar.BINS) return;
        knock(ms, at, quiet);
        pings++;
        sound = soundLast = quiet;
        high = highLast = up;
        if (!pocket && eyeWas(ms) != null) {
            Chirped c = new Chirped();
            note(c, ms, at);
            c.loud = Glide.standout(profile);
            chirps.add(c);
            return;
        }
        slide(ms, at, profile);
        boolean moving = moving(ms);
        double[] far = echoes.pick(profile, moving);
        keep(ms, at, far, echoes.confirmed(far, other != null && other.length == Sonar.BINS ? other : null));
        // held dead still, pings are also added up to reach walls too faint to pick out one at a time
        if (!pocket && !moving && resting(ms)) {
            double[] deep = echoes.held(profile);
            keep(ms, at, deep, null);
        } else echoes.moved();
    }

    private void keep(long ms, float[] at, double[] far, float[] trust) {
        if (far.length == 0) return;
        Echo e = new Echo();
        note(e, ms, at);
        e.far = new float[far.length / 2];
        e.loud = new float[e.far.length];
        for (int i = 0; i < e.far.length; i++) {
            e.far[i] = (float) far[i * 2];
            e.loud[i] = (float) far[i * 2 + 1] * (trust == null ? 1 : trust[i]);
        }
        kept.add(e);
    }

    private void magnetic(long ms, float[] at, double strength, double up, float hum) {
        lately.add(new double[]{ms, strength, up});
        if (lately.size() > 40) lately.remove(0);
        Reading r = new Reading();
        note(r, ms, at);
        r.strength = (float) strength;
        r.hum = hum;
        r.sound = pocket ? Float.NaN : sound; // cloth rubbing on the microphone says nothing about the place
        r.high = pocket ? Float.NaN : high;
        sound = high = Float.NaN;
        r.light = pocket ? Float.NaN : light; // a pocket is dark wherever it is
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
        note(h, clock, aim);
        h.strength = strength;
        list.add(h);
    }

    /** Finds the steps each thing was heard between. Movement heard as echoes is only known a moment later. */
    private void place() {
        place(kept);
        place(readings);
        for (List<Heard> list : strengths.values()) place(list);
        place(knocks);
        place(noticed);
        place(ranges);
        place(loose);
        base = new double[began.size()];
        for (int i = 0; i < base.length; i++) base[i] = eyeBase(i, i == 0 ? Double.NaN : base[i - 1]);
    }

    private double[] base = {0};

    private int walkOf(long ms) {
        int i = began.size() - 1;
        while (began.get(i) > ms) i--;
        return i;
    }

    private void place(List<? extends Spot> spots) {
        int k = 0;
        for (Spot e : spots) {
            k = after(e.ms, k);
            if (!e.seen) { e.step = k; e.part = part(e.ms, k); }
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
    private void put(Spot e, double[] gave) {
        double[] at = laps.place(e.step), then = laps.place(e.step + 1);
        double off = laps.turned(e.step), c = Math.cos(off), s = Math.sin(off);
        gave[3] = e.x * c - e.y * s;
        gave[4] = e.x * s + e.y * c;
        gave[5] = e.z;
        if (e.seen) {
            gave[0] = at[0] + e.ox * c - e.oy * s;
            gave[1] = at[1] + e.ox * s + e.oy * c;
            gave[2] = e.oz + base[Math.min(walkOf(e.ms), base.length - 1)];
            return;
        }
        double arm = e.pocket ? 0 : ARM;
        gave[0] = at[0] + (then[0] - at[0]) * e.part + gave[3] * arm;
        gave[1] = at[1] + (then[1] - at[1]) * e.part + gave[4] * arm;
        gave[2] = heights.get(Math.min(e.step, heights.size() - 1)) + (e.pocket ? POCKET : HAND + e.z * arm);
    }

    /** Which walks looked at each bit of floor, and which of them saw something in each bit of the room. */
    private static final class Agreed {
        private static final double NEAR = 0.3, AREA = 1; // metres: as near as two walks line up, and as wide as one look
        final Map<Long, Long> saw = new HashMap<>(), looked = new HashMap<>();

        static long cell(double x, double y, double z, double wide) {
            return (long) Math.floor(x / wide) << 42 ^ ((long) Math.floor(y / wide) & 0x1fffff) << 21 ^ (long) Math.floor(z / wide) & 0x1fffff;
        }

        /** Where three or more walks looked, what only one of them saw was a chair, a leg or a slip. */
        boolean on(double x, double y, double z) {
            if (Long.bitCount(looked.getOrDefault(cell(x, y, 0, AREA), 0L)) < 3) return true;
            long by = 0;
            for (int i = -1; i <= 1; i++) for (int j = -1; j <= 1; j++) for (int k = -1; k <= 1; k++)
                by |= saw.getOrDefault(cell(x + i * NEAR, y + j * NEAR, z + k * NEAR, NEAR), 0L);
            return Long.bitCount(by) > 1;
        }
    }

    /** Null until there are enough walks for them to outvote one. */
    private Agreed agreed() {
        if (walks < 3) return null;
        Agreed all = new Agreed();
        for (Glimpse g : glimpses) {
            double[] at = laps.place(g.step);
            double off = laps.turned(g.step), c = Math.cos(off), s = Math.sin(off), ground = heights.get(Math.min(g.step, heights.size() - 1));
            long bit = 1L << (g.walk & 63);
            for (int i = 0; i < g.at.length; i += 3) {
                double x = at[0] + g.at[i] * c - g.at[i + 1] * s, y = at[1] + g.at[i] * s + g.at[i + 1] * c;
                all.looked.merge(Agreed.cell(x, y, 0, Agreed.AREA), bit, (a, b) -> a | b);
                double z = g.at[i + 2] + base[walkOf(g.ms)];
                if (Math.abs(z - ground) >= 0.25) all.saw.merge(Agreed.cell(x, y, z, Agreed.NEAR), bit, (a, b) -> a | b); // the floor is everywhere
            }
        }
        return all;
    }

    /** The room as the camera saw it. A spot has to be seen more than once. */
    private float[] shape(Picture p) {
        int points = 0;
        for (Glimpse g : glimpses) points += g.at.length / 3;
        boolean fine = points > glimpses.size() * 150; // older maps kept fewer
        double CELL = p.cell = fine ? 0.06 : Mapper.CELL;
        Grid grid = new Grid(CELL), floors = new Grid(Mapper.CELL * 1.5);
        for (Glimpse g : glimpses) {
            double[] at = laps.place(g.step);
            double off = laps.turned(g.step), c = Math.cos(off), s = Math.sin(off);
            java.util.Set<Integer> once = new java.util.HashSet<>();
            double base = this.base[walkOf(g.ms)];
            for (int i = 0; i < g.at.length; i += 3) {
                double z = g.at[i + 2] + base;
                double x = at[0] + g.at[i] * c - g.at[i + 1] * s, y = at[1] + g.at[i] * s + g.at[i + 1] * c;
                double level = heights.get(Math.min(g.step, heights.size() - 1));
                // depth is only good to a hand's width or so, and a rough floor would hide what stands on it
                boolean flat = Math.abs(z - level) < 0.25;
                int key = flat ? floors.key(x, y, level) : grid.key(x, y, z);
                if (once.add(flat ? ~key : key)) (flat ? floors : grid).add(key, 1);
            }
        }
        Agreed agreed = agreed();
        List<float[]> list = new ArrayList<>();
        grid.each((x, y, z, v, key) -> {
            if (agreed != null && !agreed.on(x, y, z)) return;
            float around = v;
            for (int d = 0; d < 6; d++) {
                double q = d % 2 == 0 ? CELL : -CELL;
                around += 0.5f * grid.get(grid.key(x + (d < 2 ? q : 0), y + (d / 2 == 1 ? q : 0), z + (d > 3 ? q : 0)));
            }
            if (around >= 2 && (!fine || v >= 2)) list.add(new float[]{(float) x, (float) y, (float) z, Math.min(1, around / 10)});
        });
        List<float[]> under = new ArrayList<>();
        floors.each((x, y, z, v, key) -> { if (v >= 2) under.add(new float[]{(float) x, (float) y, (float) z}); });
        p.ground = new float[under.size() * 3];
        for (int i = 0; i < under.size(); i++) System.arraycopy(under.get(i), 0, p.ground, i * 3, 3);
        float[] out = new float[list.size() * 4];
        for (int i = 0; i < list.size(); i++) System.arraycopy(list.get(i), 0, out, i * 4, 4);
        return out;
    }

    static String facts(double bySight, double bySteps, double missed) {
        if (bySight + bySteps == 0) return "";
        // with no camera at all there is nothing to say about it
        String sight = bySight > 0 ? "Camera followed " + Math.round(100 * bySight / (bySight + bySteps)) + "% of it. " : "";
        return sight + (missed > 0 ? "Came back to a spot " + Math.round(missed * 3.281) + " ft off, then lined up" : "No loop closed");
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
        out.facts = facts(bySight, bySteps, laps.missed);
        out.unread = unread;
        out.newer = newer;
        out.names = new ArrayList<>(names);
        if (!ranges.isEmpty() && clock - ranges.get(ranges.size() - 1).ms < 4000) out.apart = ranges.get(ranges.size() - 1).metres;
        else if (!loose.isEmpty() && clock - loose.get(loose.size() - 1).ms < 4000) out.apart = loose.get(loose.size() - 1).metres;
        out.stayMagnetic = stayMagnetic;
        out.staySound = staySound;
        out.taps = taps();
        double[] dot = new double[6];
        for (Noticed n : noticed) {
            put(n, dot);
            out.changes.add(new Dot((float) dot[0], (float) dot[1], (float) (dot[2] + (n.pocket ? HAND - POCKET : 0)), n.moment, n.text));
        }
        out.echoes = kept.size() + chirps.size();
        out.path = new float[(laps.count() + 1) * 3];
        out.leapt = new boolean[laps.count() + 1];
        for (int i = 0; i <= laps.count(); i++) {
            double[] p = laps.place(i);
            out.path[i * 3] = (float) p[0]; out.path[i * 3 + 1] = (float) p[1]; out.path[i * 3 + 2] = heights.get(i);
            out.leapt[i] = leaps.contains(i);
            if (i > 0 && !out.leapt[i]) out.metres += Math.hypot(p[0] - laps.place(i - 1)[0], p[1] - laps.place(i - 1)[1]);
        }
        double[] me = new double[6];
        Spot here = new Spot();
        note(here, clock, aim);
        put(here, me);
        out.seeing = seeing(clock);
        for (int i = 0; i < 6; i++) out.me[i] = (float) me[i];
        if (!everything) return out;
        out.stay = stay();
        out.shape = shape(out);
        out.walls = walls();
        if (chirps.size() > 60) {
            float[] sure = Overlay.walls(aimed(), out.ground);
            out.walls = java.util.Arrays.copyOf(out.walls, out.walls.length + sure.length);
            System.arraycopy(sure, 0, out.walls, out.walls.length - sure.length, sure.length);
        }
        out.room = Room.of(out.walls, out.taps, out.ground, out.path);
        along = out.room.along;
        out.magnetic = floorOf(r -> r.strength);
        out.sound = floorOf(r -> r.sound);
        out.high = floorOf(r -> r.high);
        out.hum = floorOf(r -> r.hum);
        out.light = floorOf(r -> r.light);
        out.walls = Room.company(out.walls);
        out.shape = Room.company(out.shape);
        double[] at = new double[6];
        for (Device d : devices.values()) {
            List<Heard> all = strengths.get(d.kind + d.address);
            Device copy = new Device();
            copy.kind = d.kind; copy.address = d.address; copy.name = d.name; copy.last = d.last; copy.best = d.best;
            copy.heard = new float[all.size() * 4];
            List<double[]> spots = new ArrayList<>();
            int i = 0;
            for (Heard h : all) {
                put(h, at);
                copy.heard[i++] = (float) at[0]; copy.heard[i++] = (float) at[1]; copy.heard[i++] = (float) at[2]; copy.heard[i++] = h.strength;
                spots.add(new double[]{at[0], at[1], h.strength});
                copy.height += at[2] / all.size();
            }
            if (chosen.equals(d.kind + d.address) && !d.kind.equals(Signals.CELL)) copy.place = Locate.find(spots);
            out.devices.add(copy);
        }
        out.signals = Signals.floor(out.devices, out.magnetic, along);
        out.devices.sort((a, b) -> b.best - a.best);
        return out;
    }

    private double along; // tiles lie square to the walls
    static final int SURE = 4; // passes that make a spot fully solid

    /** One average for each quarter metre of floor. It takes more than one pass to look solid. */
    private float[] floorOf(java.util.function.Function<Reading, Float> what) {
        Map<Long, double[]> cells = new HashMap<>();
        double[] at = new double[6];
        double co = Math.cos(along), si = Math.sin(along);
        for (Reading r : readings) {
            float v = what.apply(r);
            if (Float.isNaN(v)) continue;
            put(r, at);
            long i = Math.round((at[0] * co + at[1] * si) / FLOOR), j = Math.round((at[1] * co - at[0] * si) / FLOOR), k = Math.round((at[2] - HAND) / 1.5);
            double[] c = cells.computeIfAbsent((i + 4096) << 32 | (j + 4096) << 8 | k + 64, key -> new double[]{(i * co - j * si) * FLOOR, (i * si + j * co) * FLOOR, 0, 0, 0, 0, -99999});
            c[2] += at[2]; c[3] += v; c[4]++;
            if (r.ms - c[6] > 8000) c[5]++; // a separate visit
            c[6] = r.ms;
        }
        float[] out = new float[cells.size() * 5];
        int n = 0;
        for (double[] c : cells.values()) {
            out[n++] = (float) c[0]; out[n++] = (float) c[1]; out[n++] = (float) (c[2] / c[4]);
            out[n++] = (float) (c[3] / c[4]);
            out[n++] = (float) Math.min(1, c[5] / SURE);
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
        for (int i = 0; i < from.length; i++) { Echo e = kept.get(i); put(e, from[i]); }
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

    /** Every chirp the camera placed: where the speaker was, which way it faced, and what came back. */
    private List<Overlay.Chirp> aimed() {
        List<Overlay.Chirp> list = new ArrayList<>();
        double[] at = new double[6];
        for (Chirped c : chirps) {
            put(c, at);
            double flat = Math.hypot(at[3], at[4]);
            if (flat < 0.5) continue; // pointed at the floor or the ceiling
            list.add(new Overlay.Chirp(at[0] + at[3] * Overlay.TIP, at[1] + at[4] * Overlay.TIP, at[2], at[3] / flat, at[4] / flat, c.loud));
        }
        return list;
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
