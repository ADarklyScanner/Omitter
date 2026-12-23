package site.referralmarket.liminalmap;

import java.util.ArrayList;
import java.util.List;

/** Walks a person through the pretend home and writes down what the phone would sense, with the drift a real one has. */
final class Walk {
    final PretendHome home;
    final List<String> lines = new ArrayList<>();
    final List<double[]> truth = new ArrayList<>(); // where it really was, and when
    double x, y, facing, drift, scale;
    long ms = 1000;
    boolean pocket, perfect, camera, wander; // wander: pointing around while walking
    double[] first;
    final List<double[]> seenAt = new ArrayList<>(); // where the phone really was while the camera watched
    double startX, startY, turned; // where the camera calls zero, and which way it calls ahead
    private final Chirp chirp;
    private final Sonar sonar;
    private float[] aimNow = {1, 0, 0};
    double hiss = 12;
    int dots = 40; // how much the camera picks out at a time
    int count;
    String[][] devices = {}; // kind, address, name, x, y, z, strength a metre away
    int deaf;

    Walk(PretendHome home, double x, double y) { this(home, x, y, Chirp.silent()); }

    Walk(PretendHome home, double x, double y, Chirp chirp) {
        this.chirp = chirp;
        this.home = home;
        this.x = x; this.y = y;
        startX = x; startY = y;
        truth.add(new double[]{x, y, ms});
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
        if (camera && !pocket) {
            drift = turned; // the camera keeps directions true
            double[] e = eye(at[0], at[1]);
            if (first == null) first = new double[]{at[0], at[1]}; // the map counts from here
            seenAt.add(new double[]{at[0], at[1], ms});
            lines.add(Mapper.camera(ms, (float) (e[0] + home.random.nextGaussian() * 0.01), (float) (e[1] + home.random.nextGaussian() * 0.01), (float) (at[2] - 1.2)));
            if (count % 4 == 0) {
                List<Float> points = new ArrayList<>();
                for (int i = 0; i < dots; i++) {
                    double a = azimuth + home.random.nextGaussian() * 0.35, u = up - 0.6 + home.random.nextGaussian() * 0.3;
                    double[] hit = home.look(at, Math.cos(a) * Math.cos(u), Math.sin(a) * Math.cos(u), Math.sin(u));
                    if (hit == null) continue;
                    double[] h = eye(hit[0] + home.random.nextGaussian() * 0.03, hit[1] + home.random.nextGaussian() * 0.03);
                    points.add((float) h[0]); points.add((float) h[1]); points.add((float) (hit[2] - 1.2 + home.random.nextGaussian() * 0.03));
                }
                float[] p = new float[points.size()];
                for (int i = 0; i < p.length; i++) p[i] = points.get(i);
                lines.add(Mapper.shape(ms, p));
            }
        }
        double[] f = home.field(at[0], at[1], at[2]);
        lines.add(Mapper.magnet(ms, seen(azimuth, up), f[0] + home.random.nextGaussian() * 0.5, f[1] + home.random.nextGaussian() * 0.8, home.hum(at) + Math.abs(home.random.nextGaussian()) * 0.05));
        if (++count % 4 == 0) for (String[] d : devices) {
            double r = Math.max(0.3, Math.sqrt(sq(at[0] - num(d[3])) + sq(at[1] - num(d[4])) + sq(at[2] - num(d[5]))));
            if (d[0].equals("Bluetooth") || count % 40 == 0) lines.add(Mapper.device(ms, d[0], d[1], (int) (num(d[6]) - 22 * Math.log10(r) + home.random.nextGaussian() * 4), d[2]));
        }
        if (pocket) return;
        for (int i = 0; i < 1; i++) {
            float[] real = {(float) (Math.cos(azimuth) * c), (float) (Math.sin(azimuth) * c), (float) Math.sin(up)};
            aimNow = seen(azimuth, up);
            short[] s = home.hear(chirp, at, real, hiss);
            sonar.feed(s, 0, 1, s.length);
        }
    }

    private double[] eye(double px, double py) {
        double dx = px - startX, dy = py - startY, c = Math.cos(turned), s = Math.sin(turned);
        return new double[]{dx * c - dy * s, dx * s + dy * c};
    }

    void to(double tx, double ty) {
        while (Math.hypot(tx - x, ty - y) > 0.35) {
            double want = Math.atan2(ty - y, tx - x) + home.random.nextGaussian() * 0.05;
            double length = Math.min(Math.hypot(tx - x, ty - y), 0.62 + home.random.nextGaussian() * 0.04);
            if (camera) for (double turn; Math.abs(turn = Math.IEEEremainder(want - facing, 2 * Math.PI)) > 0.3; ) { ms += 125; facing += Math.signum(turn) * 0.25; sense(facing, 0); }
            for (int i = 0; i < 4; i++) {
                ms += 125;
                x += Math.cos(want) * length / 4;
                y += Math.sin(want) * length / 4;
                sense(want, home.random.nextGaussian() * 0.08);
            }
            facing = want;
            drift += home.random.nextGaussian() * Math.toRadians(1.2) + Math.toRadians(0.15);
            if (perfect) drift = 0;
            lines.add(perfect ? Mapper.step(ms, want, length) : Mapper.step(ms, want + drift + home.random.nextGaussian() * 0.03, length * scale * (1 + home.random.nextGaussian() * 0.06)));
            truth.add(new double[]{x, y, ms});
        }
    }

    /** Walks so smoothly that no step is felt. */
    void shuffle(double tx, double ty, double speed) {
        while (Math.hypot(tx - x, ty - y) > 0.15) {
            double want = Math.atan2(ty - y, tx - x), turn = Math.IEEEremainder(want - facing, 2 * Math.PI);
            facing += Math.max(-0.12, Math.min(0.12, turn));
            if (Math.abs(turn) < 0.6) { x += Math.cos(want) * speed * 0.12; y += Math.sin(want) * speed * 0.12; }
            ms += 120;
            sense(facing + (wander ? 1.2 : 0.1) * Math.sin(ms / 2500.0), camera ? 0.4 : 0.1);
            truth.add(new double[]{x, y, ms});
        }
    }

    /** Stands still and points the phone around like a flashlight. */
    void sweep() {
        for (double up : new double[]{0, 0.6, -0.6}) {
            for (int i = 0; i < 72; i++) { ms += 120; sense(facing + i * Math.PI / 36, up + home.random.nextGaussian() * 0.05); }
        }
        if (!camera) { ms += 1500; return; }
        for (int i = 0; i < 12; i++) { ms += 125; sense(facing, 0); } // a camera watches pauses and turns too
    }
}
