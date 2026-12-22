package site.referralmarket.fieldplay;

import java.util.Locale;

/** Judgement calls with no Android in them, so each build can test them. */
final class Rules {
    private Rules() { }

    private static boolean any(String text, String... words) {
        for (String w : words) if (text.contains(w)) return true;
        return false;
    }

    /** True when the outputs that were on could move this reading all by themselves. */
    static boolean self(String signal, int mask) {
        String s = signal.toLowerCase(Locale.US);
        boolean buzz = (mask & (1 << Config.VIBRATE)) != 0;
        boolean sound = (mask & (1 << Config.SPEAKER)) != 0;
        boolean light = (mask & ((1 << Config.TORCH) | (1 << Config.SCREEN))) != 0;
        boolean motion = any(s, "movement", "rotation", "gravity", "acceler", "gyro", "orient", "tilt", "motion",
                "step", "pose", "game");
        boolean magnet = any(s, "magnet", "compass", "geomag", "orient");
        if (motion && (buzz || sound)) return true;
        // the speaker and motor have magnets of their own, and the flash draws a lot of current
        if (magnet && (buzz || sound || (mask & (1 << Config.TORCH)) != 0)) return true;
        if (s.contains("sound") && (sound || buzz)) return true;
        if (s.contains("pressure") && (sound || buzz)) return true;
        if (any(s, "light", "camera", "proximity", "color", "cct", "flicker") && light) return true;
        return false;
    }

    /** At least 4 of 6, and at least 3 more than the blank trials. */
    static boolean convincing(int with, int blank) { return with >= 4 && with - blank >= 3; }

    static String progress(int done, int of) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 20; i++) b.append(i < done * 20 / of ? '\u2588' : '\u2591');
        return b.toString();
    }

    static String plain(String signal, float from, float to) {
        boolean up = to > from;
        switch (signal) {
            case "Magnetic field": return "Something magnetic changed nearby";
            case "Light": return up ? "It got brighter" : "It got darker";
            case "Movement": return up ? "The phone was moved or bumped" : "The phone settled down";
            case "Rotation": return up ? "The phone was turned" : "The phone stopped turning";
            case "Air pressure": return "Air pressure shifted (a door, or a change of height)";
            case "Proximity": return up ? "Something moved away from the top" : "Something came close to the top";
            case "Sound level": return up ? "A sound" : "It got quieter";
            case "Bluetooth devices": return up ? "More Bluetooth things appeared" : "Some Bluetooth things went quiet";
            case "Wi-Fi networks": return up ? "More Wi-Fi appeared" : "Some Wi-Fi dropped off";
            case "Battery temp": return up ? "The phone warmed up" : "The phone cooled down";
            case "Strongest Bluetooth": return up ? "A Bluetooth thing got closer" : "A Bluetooth thing got farther";
            case "Strongest Wi-Fi": return up ? "Wi-Fi got stronger" : "Wi-Fi got weaker";
            case "Cell signal": return up ? "Cell signal got stronger" : "Cell signal got weaker";
            case "GPS satellites": return up ? "More satellites in view" : "Fewer satellites in view";
            case "Camera view": return "The camera saw something change";
            case "Radio burst": return "A radio signal (a remote, maybe)";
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
