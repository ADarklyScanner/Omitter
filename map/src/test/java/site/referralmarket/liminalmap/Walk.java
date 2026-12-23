package site.referralmarket.liminalmap;

import java.util.ArrayList;
import java.util.List;

/** Walks a person through the pretend home and writes down what the phone would sense, with the drift a real one has. */
final class Walk {
    final PretendHome home;
    final List<String> lines = new ArrayList<>();
    final List<double[]> truth = new ArrayList<>(); // where each step really ended
    double x, y, facing, drift, scale;
    long ms = 1000;
    boolean pocket, perfect;
    private final Chirp chirp;
    private final Sonar sonar;
    private float[] aimNow = {1, 0, 0};
    double hiss = 12;
    int count;
    String[][] devices = {}; // kind, address, name, x, y, z, strength a metre away
    int deaf;

    Walk(PretendHome home, double x, double y) { this(home, x, y, Chirp.silent()); }

    Walk(PretendHome home, double x, double y, Chirp chirp) {
        this.chirp = chirp;
        this.home = home;
        this.x = x; this.y = y;
        truth.add(new double[]{x, y});
        scale = 1 + home.random.nextGaussian() * 0.05;
        sonar = new Sonar(chirp, new Sonar.Listener() {
            @Override public void ping(long at, double direct, double quiet, double high, byte[] profile) { lines.add(Mapper.ping(ms, aimNow, quiet, high, profile)); }
            @Override public void deaf() { deaf++; }
        });
    }

    private static double sq(double x) { return x * x; }
    private static double num(String s) { return Double.parseDouble(s); }

    private float[] seen(double azimuth, double up) { // what the phone believes, drift included
        return new float[]{(float) (Math.cos(azimuth + drift) * Math.cos(up)), (float) (Math.sin(azimuth + drift) * Math.cos(up)), (float) Math.sin(up)};
    }

    private void sense(double azimuth, double up) {
        double c = Math.cos(up), arm = pocket ? 0 : 0.4;
        double[] at = {x + Math.cos(azimuth) * c * arm, y + Math.sin(azimuth) * c * arm, pocket ? 0.9 : 1.2 + Math.sin(up) * arm};
        double[] f = home.field(at[0], at[1], at[2]);
        lines.add(Mapper.magnet(ms, seen(azimuth, up), f[0] + home.random.nextGaussian() * 0.5, f[1] + home.random.nextGaussian() * 0.8, home.hum(at) + Math.abs(home.random.nextGaussian()) * 0.05));
        if (++count % 4 == 0) for (String[] d : devices) {
            double r = Math.max(0.3, Math.sqrt(sq(at[0] - num(d[3])) + sq(at[1] - num(d[4])) + sq(at[2] - num(d[5]))));
            if (d[0].equals("Bluetooth") || count % 40 == 0) lines.add(Mapper.device(ms, d[0], d[1], (int) (num(d[6]) - 22 * Math.log10(r) + home.random.nextGaussian() * 4), d[2]));
        }
        if (pocket) return;
        for (int i = 0; i < 2; i++) {
            float[] real = {(float) (Math.cos(azimuth) * c), (float) (Math.sin(azimuth) * c), (float) Math.sin(up)};
            aimNow = seen(azimuth, up);
            short[] s = home.hear(chirp, at, real, hiss);
            sonar.feed(s, 0, 1, s.length);
        }
    }

    void to(double tx, double ty) {
        while (Math.hypot(tx - x, ty - y) > 0.35) {
            double want = Math.atan2(ty - y, tx - x) + home.random.nextGaussian() * 0.05;
            double length = Math.min(Math.hypot(tx - x, ty - y), 0.62 + home.random.nextGaussian() * 0.04);
            for (int i = 0; i < 2; i++) { ms += 250; sense(want, home.random.nextGaussian() * 0.08); }
            x += Math.cos(want) * length;
            y += Math.sin(want) * length;
            facing = want;
            drift += home.random.nextGaussian() * Math.toRadians(1.2) + Math.toRadians(0.15);
            if (perfect) drift = 0;
            lines.add(perfect ? Mapper.step(ms, want, length) : Mapper.step(ms, want + drift + home.random.nextGaussian() * 0.03, length * scale * (1 + home.random.nextGaussian() * 0.06)));
            truth.add(new double[]{x, y});
        }
    }

    /** Stands still and points the phone around like a flashlight. */
    void sweep() {
        for (double up : new double[]{0, 0.6, -0.6}) {
            for (int i = 0; i < 36; i++) { ms += 250; sense(facing + i * Math.PI / 18, up + home.random.nextGaussian() * 0.05); }
        }
        ms += 1500;
    }
}
