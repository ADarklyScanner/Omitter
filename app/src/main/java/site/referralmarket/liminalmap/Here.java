package site.referralmarket.liminalmap;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Everything the map knows about one spot. */
final class Here {
    private Here() { }

    /** What to call it and what it was, with a tab between. */
    static String[] tell(Mapper.Picture p, float x, float y, float z) {
        List<String> out = new ArrayList<>();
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
