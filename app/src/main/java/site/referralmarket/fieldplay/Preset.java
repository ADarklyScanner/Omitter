package site.referralmarket.fieldplay;

/** Ready-made settings. Outputs are bit flags in the order of Config.NAMES. */
final class Preset {
    final String name;
    final Config config = new Config();

    private Preset(String name, int mask, int onMs, int offMs, int strength, int hz, int rightHz, int stereo, int color) {
        this.name = name;
        config.mask = mask;
        config.onMs = onMs;
        config.offMs = offMs;
        config.strength = strength;
        config.hz = hz;
        config.rightHz = rightHz;
        config.stereo = stereo;
        config.color = color;
    }

    /** The name without its group. */
    String label() {
        String s = name.substring(name.indexOf(':') + 1).trim();
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    static final Preset[] ALL = {
            new Preset("Thrift: toy hunt", 33, 100, 2000, 90, 3000, 3000, 0, 0),
            new Preset("Thrift: middle ground", 37, 150, 1500, 80, 2500, 2500, 0, 0),
            new Preset("Toys: clap clap", 1, 30, 170, 100, 2500, 2500, 0, 0),
            new Preset("Toys: whistle", 1, 600, 900, 90, 2200, 2200, 0, 0),
            new Preset("Toys: deep voice", 1, 500, 900, 100, 250, 250, 0, 0),
            new Preset("Toys: squeak", 1, 120, 400, 90, 5000, 5000, 0, 0),
            new Preset("Toys: light wake", 32, 500, 1500, 100, 440, 440, 0, 0),
            new Preset("Toys: bump (press phone on it)", 4, 200, 600, 100, 440, 440, 0, 0),
            new Preset("Haunt: heartbeat", 5, 120, 600, 70, 60, 60, 0, 0),
            new Preset("Haunt: ghost knocks", 4, 40, 2000, 100, 440, 440, 0, 0),
            new Preset("Haunt: low moan", 1, 2000, 2000, 60, 110, 110, 0, 0),
            new Preset("Haunt: faint whine", 1, 800, 2000, 30, 12000, 12000, 0, 0),
            new Preset("Haunt: rumble", 5, 1500, 1500, 100, 45, 45, 0, 0),
            new Preset("Haunt: red glow", 64, 700, 1300, 30, 440, 440, 0, 1),
            new Preset("Haunt: green pulse", 64, 900, 900, 40, 440, 440, 0, 2),
            new Preset("Fun: cricket", 1, 40, 60, 50, 4500, 4500, 0, 0),
            new Preset("Fun: sonar ping", 1, 80, 1920, 60, 1200, 1200, 0, 0),
            new Preset("Fun: hard-to-find beep", 1, 50, 2000, 40, 3500, 3500, 0, 0),
            new Preset("Fun: metronome", 1, 20, 480, 60, 1000, 1000, 0, 0),
            new Preset("Fun: blue beacon", 96, 500, 500, 100, 440, 440, 0, 3),
            new Preset("Quiet: near-silent high", 1, 500, 500, 80, 17500, 17500, 0, 0),
            new Preset("Quiet: radios only", 24, 1000, 1000, 40, 440, 440, 0, 0),
            new Preset("Quiet: NFC tapping", 8, 300, 700, 40, 440, 440, 0, 0),
            new Preset("Quiet: Bluetooth beacon", 16, 2000, 1000, 40, 440, 440, 0, 0),
            new Preset("Hearing: 8,000 Hz", 1, 1000, 1000, 30, 8000, 8000, 0, 0),
            new Preset("Hearing: 12,000 Hz", 1, 1000, 1000, 30, 12000, 12000, 0, 0),
            new Preset("Hearing: 15,000 Hz", 1, 1000, 1000, 30, 15000, 15000, 0, 0),
            new Preset("Coil: slow pulse", 2, 500, 500, 90, 100, 100, 0, 0),
            new Preset("Coil: buzz", 2, 200, 200, 90, 440, 440, 0, 0),
            new Preset("Coil: left right", 2, 300, 300, 90, 200, 300, 2, 0),
            new Preset("Coil: two tones", 2, 1000, 500, 90, 440, 660, 1, 0),
            new Preset("Everything, gentle", 61, 500, 1500, 40, 440, 440, 0, 0),
            new Preset("Everything, full", 61, 500, 500, 100, 1000, 1000, 0, 0)
    };
}
