package site.referralmarket.liminalmap;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Everything the map knows about one spot. */
final class Here {
    private Here() { }

    /** What a device is called on screen. */
    interface Called { String call(Mapper.Device d); }

    private static final double BY = 1.2; // metres a sighting can be from a spot and still be about it

    /** The least difference the colours are stretched over, so that noise doesn't look like a pattern. */
    static float span(String layer) {
        if (layer.equals(Signals.ALL)) return 0;
        if (layer.equals(Mapper.HUM)) return 1;
        return layer.equals(Mapper.LIGHT) ? 40 : 10; // µT, dB and dBm
    }

    /** How the colours of a layer are arrived at. */
    static String explain(String layer, boolean oneDevice) {
        String same = " The colours stretch over at least %s, so places that differ by less look nearly alike.";
        if (oneDevice) return "How strongly this one device was heard at each spot, in dBm. Closer to 0 is stronger." + String.format(same, "10 dB");
        if (layer.equals(Signals.ALL)) return "Wi-Fi, Bluetooth and cell are measured differently, so their strengths aren't added. "
                + "For each kind, every spot is ranked against the rest of the map, from 0 for the weakest to 1 for the strongest, "
                + "and a spot's ranks are averaged over the kinds that reach it. It says where is busier, not by how much.";
        if (layer.equals(Mapper.MAGNETIC)) return "The average magnetic field measured on each tile, in µT. Steel, wiring, motors and magnets raise or lower it."
                + String.format(same, "10 µT");
        if (layer.equals(Mapper.HUM)) return "How fast the magnetic field flickered on each tile, in µT. Mains wiring and motors do that." + String.format(same, "1 µT");
        if (layer.equals(Mapper.SOUND)) return "How loud it was between chirps on each tile, in dB against the loudest the microphone can take." + String.format(same, "10 dB");
        if (layer.equals(Mapper.HIGH)) return "How loud the part above 18,000 Hz was on each tile, in dB." + String.format(same, "10 dB");
        if (layer.equals(Mapper.LIGHT)) return "How bright it was on each tile, in lux." + String.format(same, "40 lux");
        return "How strong " + layer + " was at each spot, in dBm, worked out from where each device was heard. Closer to 0 is stronger. "
                + "Spots it never reached are left blank." + String.format(same, "10 dB");
    }

    /** What to call it and what it was, with a tab between. */
    static String[] tell(Mapper.Picture p, float x, float y, float z) { return tell(p, x, y, z, d -> d.name.isEmpty() ? "Unnamed " + d.kind : d.name); }

    static String[] tell(Mapper.Picture p, float x, float y, float z, Called called) {
        List<String> out = new ArrayList<>();
        Mapper.Named named = nearest(p.names, x, y, Mapper.Named.NEAR);
        if (named != null) out.add("Name\t" + named.text);
        int all = near(p.layer(Signals.ALL), x, y, z, 0.6);
        if (all >= 0) out.add("All signals\tbusier than " + Math.round(under(p.layer(Signals.ALL), all) * 100) + "% of this map");
        value(out, p, Signals.WIFI, "Wi-Fi", "%.0f dBm", x, y, z);
        value(out, p, Signals.BLUETOOTH, "Bluetooth", "%.0f dBm", x, y, z);
        value(out, p, Signals.CELL, "Cell", "%.0f dBm", x, y, z);
        value(out, p, Mapper.MAGNETIC, "Magnetic", "%.0f µT", x, y, z);
        value(out, p, Mapper.HUM, "Hum", "%.1f µT", x, y, z);
        value(out, p, Mapper.SOUND, "Sound", "%.0f dB", x, y, z);
        value(out, p, Mapper.HIGH, "Too high to hear", "%.0f dB", x, y, z);
        value(out, p, Mapper.LIGHT, "Light", "%.0f lux", x, y, z);
        // what was actually heard from about here, so a colour can be checked
        Mapper.Device loudest = null;
        float most = -999;
        int heard = 0, devices = 0;
        for (Mapper.Device d : p.devices) {
            if (d.kind.equals(Signals.CELL)) continue;
            int here = 0;
            float best = -999;
            for (int i = 0; i + 3 < d.heard.length; i += 4) {
                if (Math.hypot(d.heard[i] - x, d.heard[i + 1] - y) > BY || Math.abs(d.heard[i + 2] - z) > 1.5) continue;
                here++;
                best = Math.max(best, d.heard[i + 3]);
            }
            if (here == 0) continue;
            devices++;
            heard += here;
            if (best > most) { most = best; loudest = d; }
        }
        if (loudest != null) {
            out.add("Strongest here\t" + called.call(loudest) + ", " + Math.round(most) + " dBm");
            out.add("Heard here\t" + heard + (heard == 1 ? " reading of " : " readings of ") + devices + (devices == 1 ? " device" : " devices"));
        }
        for (int i = 0; i + 2 < p.taps.length; i += 3) {
            if (Math.hypot(p.taps[i] - x, p.taps[i + 1] - y) > 0.6) continue;
            out.add("Wall tap\tyou tapped a wall here");
            break;
        }
        double wall = wall(p.room.lines, x, y, z);
        if (wall < 20) out.add("Nearest wall\t" + String.format(Locale.US, "%.0f ft", wall * 3.281));
        if (p.stay != null && Math.hypot(x - p.stay[0], y - p.stay[1]) < 1) {
            out.add("Other phone\t" + (Float.isNaN(p.stayMagnetic) ? "was about here" : String.format(Locale.US, "was about here: %.0f µT, sound %.0f dB", p.stayMagnetic, p.staySound)));
        }
        int at = near(p.magnetic, x, y, z, 0.6);
        if (at >= 0) {
            int times = Math.round(p.magnetic[at + 4] * Mapper.SURE);
            out.add("Walked over\t" + (times <= 1 ? "once, so only roughly right" : times >= Mapper.SURE ? Mapper.SURE + " times or more" : times + " times"));
        }
        return out.toArray(new String[0]);
    }

    static Mapper.Named nearest(List<Mapper.Named> names, double x, double y, double most) {
        Mapper.Named best = null;
        for (Mapper.Named n : names) {
            double d = Math.hypot(n.x - x, n.y - y);
            if (d <= most) { most = d; best = n; }
        }
        return best;
    }

    /** One sentence on where the most of what is showing was, going by the spots you named; "" when none is near it. */
    static String story(Mapper.Picture p, String layer, Called called) {
        if (p.names.isEmpty()) return "";
        if (layer.equals(Signals.WIFI) || layer.equals(Signals.BLUETOOTH)) {
            Mapper.Device loudest = null;
            float most = -999, x = 0, y = 0;
            for (Mapper.Device d : p.devices) {
                if (!d.kind.equals(layer)) continue;
                for (int i = 0; i + 3 < d.heard.length; i += 4) {
                    if (d.heard[i + 3] > most) { most = d.heard[i + 3]; loudest = d; x = d.heard[i]; y = d.heard[i + 1]; }
                }
            }
            Mapper.Named by = loudest == null ? null : nearest(p.names, x, y, 2.5);
            return by == null ? "" : "Strongest " + layer + " is " + called.call(loudest) + ", near " + by.text;
        }
        float[] v = p.layer(layer);
        if (v.length == 0 || layer.equals(Signals.CELL)) return "";
        int[] ends = Signals.ends(Signals.smooth(v), span(layer) / 2);
        if (ends == null) return "";
        Mapper.Named by = nearest(p.names, v[ends[1]], v[ends[1] + 1], 2.5);
        if (by == null) return "";
        String most = layer.equals(Signals.ALL) ? "The busiest spot" : layer.equals(Mapper.MAGNETIC) ? "The highest magnetic field"
                : layer.equals(Mapper.HUM) ? "The most hum" : layer.equals(Mapper.LIGHT) ? "The brightest spot" : "The loudest spot";
        return most + " is near " + by.text;
    }

    private static void value(List<String> out, Mapper.Picture p, String layer, String name, String form, float x, float y, float z) {
        float[] v = p.layer(layer);
        int at = near(v, x, y, z, 0.6);
        if (at >= 0) out.add(name + "\t" + String.format(Locale.US, form, v[at + 3]));
    }

    /** The closest coloured spot, or -1 when none is close. */
    static int near(float[] v, float x, float y, float z, double most) {
        int best = -1;
        double least = most * most;
        for (int i = 0; i + 4 < v.length; i += 5) {
            double d = (v[i] - x) * (v[i] - x) + (v[i + 1] - y) * (v[i + 1] - y) + (v[i + 2] - z) * (v[i + 2] - z) * 0.1;
            if (d < least) { least = d; best = i; }
        }
        return best;
    }

    private static float under(float[] v, int at) {
        int n = 0;
        for (int i = 0; i < v.length; i += 5) if (v[i + 3] < v[at + 3]) n++;
        return n / (v.length / 5f);
    }

    private static double wall(float[] lines, float x, float y, float z) {
        double best = 99;
        for (int i = 0; i + 5 < lines.length; i += 6) {
            if (Math.abs(z - 1.1 - lines[i + 4]) > 1.3) continue; // another floor
            double dx = lines[i + 2] - lines[i], dy = lines[i + 3] - lines[i + 1];
            double f = Math.max(0, Math.min(1, ((x - lines[i]) * dx + (y - lines[i + 1]) * dy) / (dx * dx + dy * dy)));
            best = Math.min(best, Math.hypot(lines[i] + dx * f - x, lines[i + 1] + dy * f - y));
        }
        return best;
    }
}
