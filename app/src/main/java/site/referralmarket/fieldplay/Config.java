package site.referralmarket.fieldplay;

/** Everything needed to repeat exactly what the phone was doing. */
final class Config {
    static final int SPEAKER = 0, COIL = 1, VIBRATE = 2, NFC = 3, BLUETOOTH = 4, TORCH = 5, SCREEN = 6, HOTSPOT = 7;
    static final String[] NAMES = {"Speaker", "Home-made coil", "Vibration motor", "NFC", "Bluetooth",
            "Flashlight", "Screen flash", "Wi-Fi hotspot"};
    static final String[] COLORS = {"white", "red", "green", "blue"};
    static final String[] STEREO = {"One coil", "Two coils, together", "Two coils, taking turns"};

    int mask, onMs = 500, offMs = 500, strength = 40, stereo, color;
    double hz = 440, rightHz = 660;

    boolean has(int mode) { return (mask & (1 << mode)) != 0; }

    Config copy() {
        Config c = new Config();
        c.mask = mask; c.onMs = onMs; c.offMs = offMs; c.strength = strength;
        c.stereo = stereo; c.color = color; c.hz = hz; c.rightHz = rightHz;
        return c;
    }

    String names() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < NAMES.length; i++) {
            if (has(i)) b.append(b.length() == 0 ? "" : " + ").append(NAMES[i]);
        }
        return b.length() == 0 ? "nothing" : b.toString();
    }

    String describe() {
        if (mask == 0) return "nothing";
        String s = names() + " (on " + onMs + " ms, off " + offMs + " ms, strength " + strength + "%";
        if (has(SPEAKER) || has(COIL)) s += ", " + Math.round(hz) + " Hz";
        if (has(COIL) && stereo != 0) s += ", right " + Math.round(rightHz) + " Hz, " + STEREO[stereo];
        if (has(SCREEN)) s += ", " + COLORS[color];
        return s + ")";
    }
}
