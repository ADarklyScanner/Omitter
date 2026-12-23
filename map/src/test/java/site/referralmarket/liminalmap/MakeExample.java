package site.referralmarket.liminalmap;

import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.zip.GZIPOutputStream;

/** Writes the example that comes with the app: a made-up two room home, walked by a made-up person. */
final class MakeExample {
    static final long SEED = 5;

    static double[][] home() {
        double h = 2.5, t = 0.1;
        return new double[][]{{-t, -t, 0, 0, 5 + t, h}, {8, -t, 0, 8 + t, 5 + t, h}, {-t, -t, 0, 8 + t, 0, h}, {-t, 5, 0, 8 + t, 5 + t, h},
                {0, 0, -t, 8, 5, 0}, {0, 0, h, 8, 5, h + t},
                {4.6, 0, 0, 4.7, 1.9, h}, {4.6, 2.9, 0, 4.7, 5, h}, // the wall between, with a doorway
                {1.5, 2.1, 0, 2.7, 2.8, 0.75}, {7.35, 1.2, 0, 8, 3.6, 0.9}};
    }

    static Walk walk(long seed) {
        PretendHome h = new PretendHome(seed, home());
        h.appliance = new double[]{7.6, 4.6, 0.8};
        Walk w = new Walk(h, 0.8, 0.8);
        w.devices = new String[][]{{"Wi-Fi", "02:00:00:00:00:01", "Home router", "0.4", "4.6", "1", "-38"},
                {"Bluetooth", "02:00:00:00:00:02", "Speaker", "6", "0.5", "1.1", "-52"}, {"Bluetooth", "02:00:00:00:00:03", "Television", "2.3", "0.2", "1", "-55"},
                {"Cell", "cell", "Cell signal", "-14", "2", "3", "-62"}};
        for (int i = 0; i < 2; i++) { // in the hand, pointing it around
            w.to(3.8, 0.9); w.sweep(); w.to(3.8, 2.4); w.to(5.5, 2.4); w.to(6.5, 1); w.sweep(); w.to(6.6, 4.1); w.sweep(); w.to(5.4, 4); w.to(5.4, 2.4);
            w.to(3.7, 2.4); w.to(3.7, 4.1); w.sweep(); w.to(0.9, 4.1); w.sweep(); w.to(0.8, 0.8);
        }
        w.lines.add(Mapper.pocket(w.ms, true));
        w.pocket = true;
        for (int i = 0; i < 6; i++) {
            double o = i % 3 * 0.25;
            w.to(3.6 + o, 0.7 + o); w.to(3.8, 2.4); w.to(5.4, 2.4); w.to(5.4 + o, 0.7); w.to(6.8 - o, 0.8 + o); w.to(6.9 - o, 4.4 - o); w.to(5.3, 4.2 - o); w.to(5.3, 2.4);
            w.to(3.7, 2.4); w.to(3.9 - o, 4.4 - o); w.to(0.6 + o, 4.3 - o); w.to(0.8 + o, 0.8);
        }
        return w;
    }

    public static void main(String[] file) throws Exception {
        try (Writer out = new OutputStreamWriter(new GZIPOutputStream(new FileOutputStream(file[0])), "UTF-8")) {
            for (String l : walk(SEED).lines) out.write(l + "\n");
        }
    }
}
