package site.referralmarket.liminalmap;

import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.util.Random;
import java.util.zip.GZIPOutputStream;

/** A made-up three bedroom house of 1,260 square feet, for pictures that show nobody's real home. */
final class MakeHouse {
    static final double W = 13, D = 9, H = 2.5, T = 0.12;

    static double[][] home() {
        return new double[][]{{-T, -T, 0, 0, D + T, H}, {W, -T, 0, W + T, D + T, H}, {-T, -T, 0, W + T, 0, H}, {-T, D, 0, W + T, D + T, H},
                {0, 0, -T, W, D, 0}, {0, 0, H, W, D, H + T},
                // between the living side and the bedrooms, with the hall opening
                {5.5, 0, 0, 5.62, 4.22, H}, {5.5, 5.3, 0, 5.62, D, H}, {0, 5, 0, 1.6, 5.12, H},
                // hall, with doors
                {5.5, 4.1, 0, 6.6, 4.22, H}, {7.45, 4.1, 0, 9.2, 4.22, H}, {10.05, 4.1, 0, W, 4.22, H},
                {5.5, 5.3, 0, 7.6, 5.42, H}, {8.45, 5.3, 0, 9.5, 5.42, H}, {10.3, 5.3, 0, 11.2, 5.42, H}, {12.05, 5.3, 0, W, 5.42, H},
                // between rooms
                {8.5, 0, 0, 8.62, 4.1, H}, {9, 5.42, 0, 9.12, D, H}, {10.7, 5.42, 0, 10.82, D, H},
                // living room: sofa, low table, television
                {0.05, 1.1, 0, 0.95, 3.4, 0.85}, {1.8, 1.7, 0, 2.4, 2.9, 0.42}, {5, 1.4, 0, 5.5, 3.1, 0.6},
                // kitchen: counters, fridge, table
                {0, 5.9, 0, 0.62, D, 0.92}, {0.62, 8.38, 0, 3.6, D, 0.92}, {3.7, 8.3, 0, 4.4, D, 1.8}, {2.5, 6, 0, 3.8, 6.9, 0.75},
                // big bedroom, second and third
                {10.9, 1.1, 0, W, 2.9, 0.6}, {8.62, 0.8, 0, 9.1, 2.3, 0.9}, {5.62, 7.3, 0, 7.6, 8.7, 0.55}, {11.5, 7.5, 0, W, D, 0.55},
                // bathrooms: tub, basin and washer; tub and basin
                {5.62, 0, 0, 7.2, 0.75, 0.55}, {8, 1.4, 0, 8.5, 2.3, 0.85}, {5.62, 2.6, 0, 6.25, 3.3, 0.9}, {9.12, 8.25, 0, 10.7, D, 0.55}, {9.12, 6.6, 0, 9.55, 7.5, 0.85}};
    }

    static Walk walk() {
        PretendHome h = new PretendHome(11, home());
        h.appliance = new double[]{4, 8.6, 0.6}; // the fridge
        double[][] steel = {{4, 8.7, 0.9}, {5.9, 2.9, 0.5}, {5.2, 2.2, 0.4}, {6.4, 0.3, 0.3}, {11.9, 2, 0.3}, {6.6, 8, 0.3}, {12.3, 8.2, 0.3}, {0.3, 7.2, 0.6}, {9.9, 8.6, 0.3}, {13, 4.7, 1}, {0.5, 2.2, 0.3}, {8.9, 1.5, 0.5}, {2, 8.7, 0.6}, {8.4, 1.9, 0.5}};
        Random r = new Random(3);
        for (int i = 0; i < steel.length; i++) {
            double k = i < 2 ? 9 : 4; // fridge and washer pull hardest
            h.iron[i] = new double[]{steel[i][0], steel[i][1], steel[i][2], r.nextGaussian() * k, r.nextGaussian() * k, r.nextGaussian() * k};
        }
        Walk w = new Walk(h, 4.4, 0.8);
        w.camera = true;
        w.dots = 200;
        w.devices = new String[][]{{"Wi-Fi", "02:00:00:00:00:01", "Home router", "5.2", "1", "0.8", "-34"}, {"Wi-Fi", "02:00:00:00:00:04", "Printer", "8.8", "1.2", "1", "-46"},
                {"Bluetooth", "02:00:00:00:00:02", "Television", "5.2", "2.4", "1", "-50"}, {"Bluetooth", "02:00:00:00:00:03", "Speaker", "1.2", "8.7", "1.1", "-52"},
                {"Bluetooth", "02:00:00:00:00:05", "Headphones", "6", "6", "0.8", "-55"}, {"Cell", "cell", "Cell signal", "-20", "-6", "4", "-58"}};
        for (int i = 0; i < 3; i++) {
            double o = i * 0.22;
            boolean look = i == 0;
            go(w, look, 1.5 + o, 0.6 + o / 2); go(w, false, 1.35, 2.2); go(w, look, 1.5, 4.2 - o); go(w, false, 2.4 + o, 4.4); go(w, false, 2.1, 5.5);
            go(w, look, 1.4 + o, 7.4); go(w, false, 2.2, 7.7); go(w, look, 4.6, 7.6 - o); go(w, false, 4.6, 5.6); go(w, false, 4.6, 4.7);
            go(w, false, 7, 4.7); go(w, false, 7, 3.4); go(w, look, 7.1 + o / 2, 1.7); go(w, false, 7, 3.4); go(w, false, 7, 4.6); // bathroom
            go(w, false, 8, 4.8); go(w, false, 8, 5.9); go(w, look, 7 + o, 6.4); go(w, look, 8.4, 8 - o); go(w, false, 8, 6); go(w, false, 8, 4.8); // second bedroom
            go(w, false, 9.6, 4.6); go(w, false, 9.6, 3.6); go(w, look, 9.9 + o, 0.8); go(w, false, 9.9, 3.2); go(w, look, 12 - o, 3.5); go(w, false, 9.7, 3.5); go(w, false, 9.7, 4.7); // big bedroom
            go(w, false, 9.9, 5.8); go(w, look, 10.1, 7.4); go(w, false, 9.9, 5.8); go(w, false, 10, 4.7); // hall bathroom
            go(w, false, 11.6, 4.8); go(w, false, 11.6, 6); go(w, look, 11.8 - o, 6.7); go(w, false, 11.6, 6); go(w, false, 11.6, 4.8); go(w, false, 12.4, 4.7); // third bedroom, end of the hall
            go(w, false, 6, 4.7 + o / 3); go(w, false, 4.4 - o, 3.8); go(w, look, 4.2 - o, 1);
        }
        return w;
    }

    private static void go(Walk w, boolean look, double x, double y) { w.to(x, y); if (look) w.sweep(); }

    public static void main(String[] file) throws Exception {
        try (Writer out = new OutputStreamWriter(new GZIPOutputStream(new FileOutputStream(file[0])), "UTF-8")) {
            for (String l : walk().lines) out.write(l + "\n");
        }
    }
}
