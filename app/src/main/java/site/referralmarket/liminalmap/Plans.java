package site.referralmarket.liminalmap;

import java.util.List;
import java.util.Locale;

/** The straightened walls as files other programs open: an SVG floor plan drawn to scale, and an OBJ model. */
final class Plans {
    private static final double FEET = 3.281, TALL = 2.4, THICK = 0.1;

    /** The same way up as the picture of the plan: squared to the walls, longest way down the page. */
    private static double turn(Room room) {
        return Math.IEEEremainder(room.longAcross ? -room.along : Math.PI / 2 - room.along, Math.PI);
    }

    /** Centimetres on the drawing, one to fifty when printed. */
    static String svg(Room room, float[] path, boolean[] leapt, List<Mapper.Named> names, String title) {
        float[] v = room.lines;
        double cos = Math.cos(turn(room)), sin = Math.sin(turn(room));
        double[] box = {1e9, 1e9, -1e9, -1e9};
        for (int i = 0; i + 5 < v.length; i += 6) for (int end = 0; end < 4; end += 2) reach(box, across(v[i + end], v[i + end + 1], cos, sin), down(v[i + end], v[i + end + 1], cos, sin));
        for (int i = 0; i + 2 < path.length; i += 3) reach(box, across(path[i], path[i + 1], cos, sin), down(path[i], path[i + 1], cos, sin));
        for (Mapper.Named n : names) reach(box, across(n.x, n.y, cos, sin), down(n.x, n.y, cos, sin));
        if (box[2] < box[0]) box = new double[]{0, 0, 100, 100};
        double left = box[0] - 60, top = box[1] - 110, wide = Math.max(box[2] - box[0] + 120, title.length() * 13 + 40), high = box[3] - box[1] + 220;
        StringBuilder s = new StringBuilder();
        s.append(say("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"%.0fmm\" height=\"%.0fmm\" viewBox=\"%.1f %.1f %.1f %.1f\" font-family=\"sans-serif\">\n",
                wide / 5, high / 5, left, top, wide, high));
        s.append("<title>").append(plain(title)).append("</title>\n");
        s.append(say("<rect x=\"%.1f\" y=\"%.1f\" width=\"%.1f\" height=\"%.1f\" fill=\"#ffffff\"/>\n", left, top, wide, high));
        s.append(say("<text x=\"%.1f\" y=\"%.1f\" font-size=\"24\" fill=\"#000000\">", left + 20, top + 36)).append(plain(title)).append("</text>\n");
        s.append("<g id=\"walked\" fill=\"none\" stroke=\"#b9a7e0\" stroke-width=\"3\" stroke-dasharray=\"8 8\">\n");
        StringBuilder run = new StringBuilder();
        for (int i = 0; i * 3 + 2 < path.length; i++) {
            if (i < leapt.length && leapt[i]) { line(s, run); run.setLength(0); }
            run.append(say("%.1f,%.1f ", across(path[i * 3], path[i * 3 + 1], cos, sin), down(path[i * 3], path[i * 3 + 1], cos, sin)));
        }
        line(s, run);
        s.append("</g>\n<g id=\"walls\" stroke=\"#241452\" stroke-width=\"10\" stroke-linecap=\"round\">\n");
        for (int i = 0; i + 5 < v.length; i += 6) {
            s.append(say("<line x1=\"%.1f\" y1=\"%.1f\" x2=\"%.1f\" y2=\"%.1f\"/>\n",
                    across(v[i], v[i + 1], cos, sin), down(v[i], v[i + 1], cos, sin), across(v[i + 2], v[i + 3], cos, sin), down(v[i + 2], v[i + 3], cos, sin)));
        }
        s.append("</g>\n<g id=\"lengths\" font-size=\"16\" fill=\"#000000\" text-anchor=\"middle\">\n");
        for (int i = 0; i + 5 < v.length; i += 6) {
            double x1 = across(v[i], v[i + 1], cos, sin), y1 = down(v[i], v[i + 1], cos, sin);
            double x2 = across(v[i + 2], v[i + 3], cos, sin), y2 = down(v[i + 2], v[i + 3], cos, sin);
            double long_ = Math.hypot(x2 - x1, y2 - y1);
            if (long_ < 80) continue; // no room to write on
            double angle = Math.toDegrees(Math.atan2(y2 - y1, x2 - x1));
            if (angle > 90) angle -= 180;
            if (angle <= -90) angle += 180; // never upside down
            double x = (x1 + x2) / 2, y = (y1 + y2) / 2;
            s.append(say("<text x=\"%.1f\" y=\"%.1f\" transform=\"rotate(%.1f %.1f %.1f)\">%.1f ft</text>\n", x, y - 10, angle, x, y, long_ / 100 * FEET));
        }
        s.append("</g>\n<g id=\"names\" font-size=\"18\" fill=\"#3b1d7a\" text-anchor=\"middle\">\n");
        for (Mapper.Named n : names) {
            double x = across(n.x, n.y, cos, sin), y = down(n.x, n.y, cos, sin);
            s.append(say("<circle cx=\"%.1f\" cy=\"%.1f\" r=\"6\"/><text x=\"%.1f\" y=\"%.1f\">", x, y, x, y - 12)).append(plain(n.text)).append("</text>\n");
        }
        double bar = 5 / FEET * 100, by = top + high - 40;
        s.append(say("</g>\n<g id=\"scale\" stroke=\"#000000\" stroke-width=\"3\"><path d=\"M%.1f %.1fv16m0 -8h%.1fm0 -8v16\"/></g>\n", left + 30, by - 8, bar));
        s.append(say("<text x=\"%.1f\" y=\"%.1f\" font-size=\"16\" fill=\"#000000\">5 ft</text>\n</svg>\n", left + 40 + bar, by + 6));
        return s.toString();
    }

    /** Metres, with up as y, as most 3D programs have it. Walls stand a room high on the floor they were found on. */
    static String obj(Room room) {
        float[] v = room.lines;
        StringBuilder s = new StringBuilder("# Omitter map. Metres, y is up.\n");
        java.util.TreeMap<Integer, double[]> floors = new java.util.TreeMap<>(); // storey: x1, z1, x2, z2, height
        int points = 0;
        for (int i = 0; i + 5 < v.length; i += 6) {
            double x1 = v[i], z1 = -v[i + 1], x2 = v[i + 2], z2 = -v[i + 3], floor = v[i + 4];
            double long_ = Math.hypot(x2 - x1, z2 - z1);
            if (long_ < 0.01) continue;
            double ox = -(z2 - z1) / long_ * THICK / 2, oz = (x2 - x1) / long_ * THICK / 2;
            s.append("o wall_").append(i / 6 + 1).append('\n');
            double[][] corners = {{x1 + ox, z1 + oz}, {x2 + ox, z2 + oz}, {x2 - ox, z2 - oz}, {x1 - ox, z1 - oz}};
            for (double up : new double[]{floor, floor + TALL}) for (double[] c : corners) s.append(say("v %.3f %.3f %.3f\n", c[0], up, c[1]));
            for (int[] face : new int[][]{{1, 2, 3, 4}, {8, 7, 6, 5}, {1, 5, 6, 2}, {2, 6, 7, 3}, {3, 7, 8, 4}, {4, 8, 5, 1}}) {
                s.append('f');
                for (int corner : face) s.append(' ').append(points + corner);
                s.append('\n');
            }
            points += 8;
            double[] f = floors.computeIfAbsent((int) Math.round(floor / 2.6), k -> new double[]{1e9, 1e9, -1e9, -1e9, floor});
            reach(f, x1, z1);
            reach(f, x2, z2);
        }
        int level = 0;
        for (double[] f : floors.values()) {
            s.append("o floor_").append(++level).append('\n');
            for (double[] c : new double[][]{{f[0], f[1]}, {f[0], f[3]}, {f[2], f[3]}, {f[2], f[1]}}) s.append(say("v %.3f %.3f %.3f\n", c[0], f[4], c[1]));
            s.append(say("f %d %d %d %d\n", points + 1, points + 2, points + 3, points + 4));
            points += 4;
        }
        return s.toString();
    }

    private static double across(double x, double y, double cos, double sin) { return (x * cos - y * sin) * 100; }

    private static double down(double x, double y, double cos, double sin) { return -(x * sin + y * cos) * 100; }

    private static void reach(double[] box, double x, double y) {
        box[0] = Math.min(box[0], x);
        box[1] = Math.min(box[1], y);
        box[2] = Math.max(box[2], x);
        box[3] = Math.max(box[3], y);
    }

    private static void line(StringBuilder s, StringBuilder points) {
        if (points.length() > 0) s.append("<polyline points=\"").append(points.toString().trim()).append("\"/>\n");
    }

    private static String say(String format, Object... with) { return String.format(Locale.US, format, with); }

    private static String plain(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replaceAll("[\\x00-\\x08\\x0b\\x0c\\x0e-\\x1f]", " ");
    }
}
