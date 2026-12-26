package site.referralmarket.fieldplay;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Judgement calls with no Android in them, so each build can test them. */
final class Rules {
    private Rules() { }

    private static boolean any(String text, String... words) {
        for (String w : words) if (text.contains(w)) return true;
        return false;
    }

    static final String LIKELY_ITSELF = "Probably the phone itself";

    /**
     * How far a reading must jump to count. Sensitivity lowers the floor only: the margin over the
     * reading's own noise stays, or steady noise would count as change after change.
     */
    static float threshold(float floor, float spread, float sensitivity) {
        return Math.max(floor / sensitivity, spread * 6 / Math.min(1, sensitivity));
    }

    /** A sensor's name without the part that only matters to Android. */
    static String sensor(String name) {
        return name.replace("-Uncalibrated", " (raw, uncorrected)").replaceAll("\\s*(Non-)?[Ww]ake-?up\\s*$", "").trim();
    }

    /** What this phone's own check found: for each reading, the outputs that move it, as bits. */
    static final Map<String, Integer> measured = new HashMap<>();

    /** True when the outputs that were on could move this reading all by themselves. */
    static boolean self(String signal, int mask) {
        if ((measured.getOrDefault(signal, 0) & mask) != 0) return true;
        if (mask != 0 && signal.startsWith("Battery ")) return true; // whatever runs draws on it and warms it
        String s = signal.toLowerCase(Locale.US);
        boolean buzz = (mask & (1 << Config.VIBRATE)) != 0;
        boolean sound = (mask & (1 << Config.SPEAKER)) != 0;
        boolean light = (mask & ((1 << Config.TORCH) | (1 << Config.SCREEN))) != 0;
        boolean motion = any(s, "movement", "rotation", "gravity", "acceler", "gyro", "orient", "tilt", "motion",
                "step", "pose", "game", "tap", "drop");
        boolean magnet = any(s, "magnet", "compass", "geomag", "orient");
        if (motion && (buzz || sound)) return true;
        // the speaker and motor have magnets of their own, and the flash draws a lot of current
        if (magnet && (buzz || sound || (mask & (1 << Config.TORCH)) != 0)) return true;
        if (s.contains("sound") && (sound || buzz)) return true;
        if (s.contains("pressure") && (sound || buzz)) return true;
        if (any(s, "light", "camera", "proximity", "color", "cct", "flicker", " als") && light) return true;
        return false;
    }

    /** At least 4 of 6, and at least 3 more than the blank trials. */
    static boolean convincing(int with, int blank) { return with >= 4 && with - blank >= 3; }

    /** Whether one output on its own made the change, over that many runs with it and as many without. */
    static boolean alone(int with, int blank, int runs) {
        return runs > 0 && with - blank >= Math.max(3, (runs + 3) / 4) && Digest.chance(with, runs, blank, runs) < 0.01;
    }

    /** Enough runs to say: tried as often as planned, or already plain either way after half. */
    static boolean settled(int with, int blank, int runs, int most) {
        if (runs >= most) return true;
        if (runs < most / 2) return false;
        return with - blank <= 1 || Digest.chance(with, runs, blank, runs) < 0.001;
    }

    /**
     * What a test showed, in one line. again is -1 when there was no second pass.
     * It says what followed what, never why.
     */
    static String result(int with, int blank, int again, int quiet, int of) {
        String first = with + " of " + of + " with it, " + blank + " of " + of + " without";
        if (again >= 0) {
            String both = first + "; then " + again + " and " + quiet;
            return convincing(with, blank) && convincing(again, quiet) ? "Linked: " + both : "Unclear, passed only once: " + both;
        }
        if (with == 0 && blank == 0) return "Seen once: did not happen again in " + of * 2 + " tries";
        if (with - blank <= 1) return "No link found: " + first;
        return "Unclear: " + first;
    }

    private static final String ADDRESS = "(?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}";
    private static final Pattern HEARD = Pattern.compile("(Heard ([^:\\n]+): )[^\\n]*?(" + ADDRESS + ")(?= \\(-?\\d+ dBm\\))|(" + ADDRESS + ")");

    /**
     * What gets shared, with every device's name and address swapped for a number. A router's
     * address can be looked up on a map, so it would tell people where this was.
     */
    static String nameless(String text) {
        Map<String, Integer> known = new HashMap<>();
        StringBuffer out = new StringBuffer();
        Matcher m = HEARD.matcher(text);
        while (m.find()) {
            String address = (m.group(3) != null ? m.group(3) : m.group(4)).toUpperCase(Locale.US);
            if (!known.containsKey(address)) known.put(address, known.size() + 1);
            String put = m.group(3) != null ? m.group(1) + m.group(2) + " " + known.get(address) : "device " + known.get(address);
            m.appendReplacement(out, Matcher.quoteReplacement(put));
        }
        return m.appendTail(out).toString();
    }

    /** The Wi-Fi channel at a frequency, in words; "" when it is not a Wi-Fi one. */
    static String channel(int mhz) {
        int n = mhz == 2484 ? 14 : mhz >= 2412 && mhz <= 2472 ? (mhz - 2407) / 5
                : mhz >= 5160 && mhz <= 5885 ? (mhz - 5000) / 5 : mhz >= 5955 && mhz <= 7115 ? (mhz - 5950) / 5 : 0;
        return n == 0 ? "" : (mhz > 5950 ? "6 GHz channel " : "channel ") + n;
    }

    /** No more digits than the size of the number deserves. */
    static String number(float v) {
        float size = Math.abs(v);
        return String.format(Locale.US, size >= 100 || v == Math.rint(v) ? "%.0f" : size >= 10 ? "%.1f" : "%.2f", v);
    }

    private static final float GRAVITY = 9.81f;

    /** "from to to", with more digits when the usual ones would make the two look the same. */
    static String change(float from, float to) {
        String a = number(from), b = number(to);
        if (a.equals(b)) {
            a = String.format(Locale.US, "%.2f", from);
            b = String.format(Locale.US, "%.2f", to);
        }
        return a + " to " + b;
    }

    static String plain(String signal, float from, float to) {
        boolean up = to > from;
        switch (signal) {
            case "Magnetic field": return up ? "The magnetic field got stronger" : "The magnetic field got weaker";
            case "Light": return up ? "It got brighter" : "It got darker";
            // the reading includes gravity: moving takes it above or below that, stopping brings it back
            case "Movement": return Math.abs(to - GRAVITY) < Math.abs(from - GRAVITY) ? "Movement stopped" : "Movement or vibration";
            case "Rotation": return up ? "The phone was turned" : "The phone stopped turning";
            case "Air pressure": return up ? "Air pressure rose" : "Air pressure fell";
            case "Proximity": return up ? "Something moved away from the top" : "Something came close to the top";
            case "Sound level": return up ? "A sound" : "It got quieter";
            case "Bluetooth devices": return up ? "More Bluetooth signals heard" : "Fewer Bluetooth signals heard";
            case "Wi-Fi networks": return up ? "More Wi-Fi networks heard" : "Fewer Wi-Fi networks heard";
            case "Battery temp": return up ? "The phone warmed up" : "The phone cooled down";
            case "Strongest Bluetooth": return up ? "A Bluetooth signal got stronger" : "A Bluetooth signal got weaker";
            case "Strongest Wi-Fi": return up ? "Wi-Fi got stronger" : "Wi-Fi got weaker";
            case "Cell signal": return up ? "Cell signal got stronger" : "Cell signal got weaker";
            case "GPS satellites": return up ? "More satellites in view" : "Fewer satellites in view";
            case "Camera view": return "The camera saw something change";
            case "Radio burst": return "A burst of radio";
            default: return signal + " changed";
        }
    }

    /**
     * Something about a Bluetooth advertisement that stays the same when its address changes.
     * Empty when it is too common to tell one thing from another.
     */
    static String trait(int company, byte[] data, String uuids) {
        // phones and trackers: marking yours must never hide a stranger's
        if (company == 76 || company == 6 || company == 224 || company == 117) return "";
        String u = uuids == null ? "" : uuids.toLowerCase(Locale.US);
        if (any(u, "0000feed", "0000feec", "0000fd5a", "0000fe2c", "0000feaa", "0000fd6f", "0000fe9f")) return "";
        if (data == null || data.length < 4) return "";
        StringBuilder b = new StringBuilder().append(company).append('.').append(data.length).append('.');
        for (int i = 0; i < 4; i++) b.append(String.format(Locale.US, "%02x", data[i] & 255));
        return b.append('.').append(u).toString();
    }
}
