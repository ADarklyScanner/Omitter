package site.referralmarket.liminalmap;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.Arrays;

/** Whole walks through made-up homes, from sound to finished map. */
public class MapperTest {
    static PretendHome room(long seed) {
        double[][] all = Arrays.copyOf(PretendHome.room(5, 4, 2.5), 7);
        all[6] = new double[]{1.8, 1.6, 0, 3.0, 2.3, 0.8}; // a table
        return new PretendHome(seed, all);
    }

    static void lap(Walk w, int lap) {
        double o = lap % 3 * 0.15;
        w.to(4 - o, 0.9 + o); w.sweep(); w.to(4 - o, 3 - o); w.sweep();
        w.to(1 + o, 3 - o); w.sweep(); w.to(1 + o, 1 + o); w.sweep();
    }

    static Mapper map(Walk w) {
        Mapper m = new Mapper();
        for (String line : w.lines) m.line(line);
        return m;
    }

    /** The turn and shift that best lay the map over the real home: x, y, turn, and how far off steps are on average. */
    static double[] lay(Walk w, Mapper m) {
        if (w.first != null) { // the camera's map can be laid over the home exactly
            double[] lay = {w.first[0], w.first[1], -w.turned, 0};
            for (double[] t : w.seenAt) {
                double[] p = m.where((long) t[2]), q = home(lay, p[0], p[1]);
                lay[3] += Math.hypot(q[0] - t[0], q[1] - t[1]) / w.seenAt.size();
            }
            return lay;
        }
        int n = w.truth.size();
        double mx = 0, my = 0, tx = 0, ty = 0, c = 0, s = 0, miss = 0;
        for (int i = 0; i < n; i++) { double[] t = w.truth.get(i), p = m.where((long) t[2]); mx += p[0] / n; my += p[1] / n; tx += t[0] / n; ty += t[1] / n; }
        for (int i = 0; i < n; i++) {
            double[] t = w.truth.get(i), p = m.where((long) t[2]);
            double a = p[0] - mx, b = p[1] - my, d = t[0] - tx, e = t[1] - ty;
            c += a * d + b * e; s += a * e - b * d;
        }
        double r = Math.atan2(s, c), co = Math.cos(r), si = Math.sin(r);
        double[] lay = {tx - (mx * co - my * si), ty - (mx * si + my * co), r, 0};
        for (int i = 0; i < n; i++) { double[] t = w.truth.get(i), p = m.where((long) t[2]), q = home(lay, p[0], p[1]); miss += Math.hypot(q[0] - t[0], q[1] - t[1]) / n; }
        lay[3] = miss;
        return lay;
    }

    static double[] home(double[] lay, double x, double y) {
        double c = Math.cos(lay[2]), s = Math.sin(lay[2]);
        return new double[]{x * c - y * s + lay[0], x * s + y * c + lay[1]};
    }

    /** Share of wall dots within 20 cm of something solid, and how many. */
    static double[] judge(Walk w, Mapper m, float[] walls) {
        double[] lay = lay(w, m);
        int near = 0;
        for (int i = 0; i < walls.length; i += 4) {
            double[] p = home(lay, walls[i], walls[i + 1]);
            double best = 9;
            for (double[] b : w.home.blocks) {
                double dx = Math.max(Math.max(b[0] - p[0], p[0] - b[3]), 0), dy = Math.max(Math.max(b[1] - p[1], p[1] - b[4]), 0), dz = Math.max(Math.max(b[2] - walls[i + 2], walls[i + 2] - b[5]), 0);
                best = Math.min(best, Math.sqrt(dx * dx + dy * dy + dz * dz));
            }
            if (best < 0.2) near++;
        }
        return new double[]{near / Math.max(1.0, walls.length / 4), walls.length / 4};
    }

    @Test public void moreLapsMakeItCleaner() {
        double once = 0, often = 0;
        for (long seed = 1; seed < 4; seed++) {
            Walk a = new Walk(room(seed), 1, 1), b = new Walk(room(seed), 1, 1);
            lap(a, 0);
            for (int i = 0; i < 7; i++) lap(b, i);
            Mapper ma = map(a), mb = map(b);
            double[] ja = judge(a, ma, ma.picture(true).walls), jb = judge(b, mb, mb.picture(true).walls);
            assertTrue("hardly any walls: " + ja[1] + ", " + jb[1], ja[1] > 300 && jb[1] > ja[1]);
            once += ja[0] / 3;
            often += jb[0] / 3;
        }
        System.out.printf("wall dots in the right place: %.0f%% after one lap, %.0f%% after seven%n", once * 100, often * 100);
        assertTrue(once > 0.65 && often > 0.76 && often > once + 0.05);
    }

    @Test public void theCameraKeepsItTrue() {
        double off = 0, right = 0, seen = 0;
        for (long seed = 1; seed < 4; seed++) {
            Walk w = new Walk(room(seed), 1, 1);
            w.camera = true;
            w.turned = seed * 0.8;
            lap(w, 0);
            w.pocket = true; // a stretch in the pocket, on steps alone
            w.lines.add(Mapper.pocket(w.ms, true));
            w.to(4, 1); w.to(4, 3);
            w.pocket = false;
            w.lines.add(Mapper.pocket(w.ms, false));
            w.to(1, 3); w.sweep();
            Mapper m = map(w);
            Mapper.Picture p = m.picture(true);
            off += lay(w, m)[3] / 3;
            right += judge(w, m, p.walls)[0] / 3;
            double[] shape = judge(w, m, p.shape);
            assertTrue("the camera hardly drew anything: " + shape[1], shape[1] > 300);
            seen += shape[0] / 3;
            assertTrue(p.seeing);
        }
        System.out.printf("with the camera: path %.2f m off, %.0f%% of sonar dots and %.0f%% of camera dots right%n", off, right * 100, seen * 100);
        assertTrue(off < 0.1 && right > 0.5 && seen > 0.9);
    }

    @Test public void tapsMarkWalls() {
        Mapper m = new Mapper();
        byte[] nothing = new byte[Sonar.BINS];
        for (int i = 0; i < 200; i++) {
            long ms = 1000 + i * 120;
            m.line(Mapper.camera(ms, i * 0.01f, 0, 0));
            boolean knock = i == 100, shout = i == 150, bump = i == 180;
            m.line(Mapper.ping(ms, new float[]{0, 1, 0}, knock || shout ? 52 : 27, 3, nothing));
            m.line("A\t" + ms + "\t0 0 0 0,0 " + (knock || bump ? 200 : 5) + " 0 40,0 0 0 80,");
        }
        float[] taps = m.picture(false).taps;
        assertEquals("only the knock with a jolt", 3, taps.length);
        assertEquals(1.0, taps[0], 0.1); // where the phone was then, and the end of it
        assertEquals(Overlay.TIP, taps[1], 0.02);
    }

    @Test public void aSecondCameraWalkLandsOnTheFirst() {
        for (long seed = 1; seed < 4; seed++) {
            PretendHome h = room(seed);
            Walk a = new Walk(h, 1, 1), b = new Walk(h, 1.1, 0.95);
            a.camera = b.camera = true;
            b.turned = 2; // the camera calls a new direction ahead each time
            lap(a, 0); lap(b, 0);
            Mapper m = map(a);
            m.line(Mapper.again());
            for (String l : b.lines) m.line(l);
            double[] lay = lay(a, m);
            double miss = 0;
            for (double[] t : b.seenAt) {
                double[] p = m.where((long) t[2] + a.ms + 60000), q = home(lay, p[0], p[1]);
                miss += Math.hypot(q[0] - t[0], q[1] - t[1]) / b.seenAt.size();
            }
            System.out.printf("second camera walk %.2f m off%n", miss);
            assertTrue("seed " + seed + ": second walk " + miss + " m off", miss < 0.6);
            double[] shape = judge(a, m, m.picture(true).shape);
            assertTrue("shape " + shape[0], shape[0] > 0.6);
        }
    }

    @Test public void gentleWalkingIsHeard() {
        double right = 0, off = 0;
        for (long seed = 1; seed < 4; seed++) {
            Walk w = new Walk(room(seed), 1, 1);
            w.shuffle(4, 1, 0.3); w.sweep(); w.shuffle(4, 3, 0.3); w.sweep(); w.shuffle(1, 3, 0.3); w.sweep();
            for (String l : w.lines) assertFalse("no step is felt", l.startsWith("S"));
            Mapper m = map(w);
            off += lay(w, m)[3] / 3;
            right += judge(w, m, m.picture(true).walls)[0] / 3;
        }
        System.out.printf("walking too gently to feel: path %.2f m off, %.0f%% of wall dots right%n", off, right * 100);
        assertTrue(off < 0.5 && right > 0.5);
    }

    @Test public void standingAndPointingAroundIsNotMoving() {
        for (long seed = 1; seed < 4; seed++) {
            Walk w = new Walk(room(seed), 2, 1.2);
            w.sweep(); w.sweep();
            assertTrue("moved " + map(w).picture(false).metres, map(w).picture(false).metres < 0.9);
        }
    }

    @Test public void lapsLineUp() {
        double raw = 0, fixed = 0;
        for (long seed = 1; seed < 9; seed++) {
            Walk w = new Walk(new PretendHome(seed, PretendHome.room(9, 7, 2.5)), 1, 1);
            w.pocket = true;
            for (int i = 0; i < 8; i++) { w.to(8, 1); w.to(8, 6); w.to(5, 6); w.to(5, 3); w.to(1, 3); if (i % 3 == 2) { w.to(5, 3); w.to(1, 3); } w.to(1, 1); }
            Mapper with = new Mapper(), without = new Mapper();
            with.line(Mapper.pocket(0, true));
            for (String l : w.lines) { with.line(l); if (l.startsWith("S")) without.line(l); }
            double f = lay(w, with)[3];
            assertTrue("seed " + seed + " off by " + f, f < 0.5);
            fixed += f / 8;
            raw += lay(w, without)[3] / 8;
        }
        System.out.printf("eight laps: steps alone %.2f m off, lined up %.2f m off%n", raw, fixed);
        assertTrue(fixed < raw * 0.5);
    }

    @Test public void nothingToRecogniseMeansNothingMoved() {
        PretendHome flat = new PretendHome(2, PretendHome.room(9, 7, 2.5));
        for (double[] i : flat.iron) i[3] = i[4] = i[5] = 0;
        Walk w = new Walk(flat, 1, 1);
        w.pocket = true;
        for (int i = 0; i < 4; i++) { w.to(8, 1); w.to(8, 6); w.to(1, 6); w.to(1, 1); }
        assertEquals(0, map(w).laps.matches.size());
    }

    @Test public void aSecondWalkLandsOnTheFirst() {
        double all = 0;
        for (long seed = 1; seed < 9; seed++) {
            PretendHome h = new PretendHome(seed, PretendHome.room(9, 7, 2.5));
            Walk a = new Walk(h, 1, 1), b = new Walk(h, 1.2, 0.9); // not quite the same spot
            b.drift = 1.1; // and the phone's idea of north is new each time
            for (Walk w : new Walk[]{a, b}) { w.pocket = true; for (int i = 0; i < 3; i++) { w.to(8, 1); w.to(8, 6); w.to(1, 6); w.to(1, 1); } }
            Mapper m = map(a);
            m.line(Mapper.again());
            for (String l : b.lines) m.line(l);
            double[] lay = lay(a, m);
            double miss = 0;
            for (int i = 0; i < b.truth.size(); i++) {
                double[] p = m.where((long) b.truth.get(i)[2] + a.ms + 60000), q = home(lay, p[0], p[1]);
                miss += Math.hypot(q[0] - b.truth.get(i)[0], q[1] - b.truth.get(i)[1]) / b.truth.size();
            }
            assertTrue("seed " + seed + ": second walk " + miss + " m off", miss < 1);
            all += miss / 8;
        }
        System.out.printf("a second walk lands %.2f m off on average%n", all);
        assertTrue(all < 0.6);
    }

    @Test public void quietAndBusySpots() {
        PretendHome h = new PretendHome(1, PretendHome.room(9, 7, 2.5));
        h.appliance = new double[]{8.5, 6, 1};
        Walk w = new Walk(h, 1, 1);
        w.pocket = true;
        w.devices = new String[][]{{"Wi-Fi", "aa", "Router", "8", "1", "1", "-35"}, {"Bluetooth", "bb", "Speaker", "7.5", "1.5", "1", "-50"}};
        for (int i = 0; i < 6; i++) { w.to(8, 1); w.to(8, 6); w.to(1, 6); w.to(1, 1); }
        Mapper m = map(w);
        Mapper.Picture p = m.picture(true);
        double[] lay = lay(w, m);
        for (String kind : new String[]{Signals.ALL, Signals.WIFI, Signals.BLUETOOTH}) {
            float[] v = p.signals.get(kind);
            int[] ends = Signals.ends(v, 0.01);
            double[] low = home(lay, v[ends[0]], v[ends[0] + 1]), high = home(lay, v[ends[1]], v[ends[1] + 1]);
            assertTrue(kind + " busiest at " + Arrays.toString(high), Math.hypot(high[0] - 7.8, high[1] - 1.2) < 2);
            assertTrue(kind + " quietest at " + Arrays.toString(low), Math.hypot(low[0] - 7.8, low[1] - 1.2) > 5);
        }
        int[] hum = Signals.ends(p.hum, 0.5);
        double[] at = home(lay, p.hum[hum[1]], p.hum[hum[1] + 1]);
        assertTrue("hum at " + Arrays.toString(at), Math.hypot(at[0] - 8.2, at[1] - 6) < 1.2);
    }

    @Test public void aCutOffWalkIsReadUpToTheCut() throws Exception {
        Walk w = new Walk(new PretendHome(1, PretendHome.room(9, 7, 2.5)), 1, 1);
        w.pocket = true;
        w.to(8, 1); w.to(8, 6);
        java.io.ByteArrayOutputStream file = new java.io.ByteArrayOutputStream();
        java.io.Writer out = new java.io.OutputStreamWriter(new java.util.zip.GZIPOutputStream(file, 4096, true), "UTF-8");
        for (int i = 0; i < w.lines.size(); i++) { out.write(w.lines.get(i) + "\n"); if (i % 20 == 19) out.flush(); }
        out.close();
        byte[] all = file.toByteArray();
        int before = 0;
        for (int cut = 0; cut <= all.length; cut += 7) {
            int[] n = {0};
            Mapper m = new Mapper();
            Lines.read(new java.io.ByteArrayInputStream(all, 0, cut), line -> { n[0]++; m.line(line); });
            assertTrue("cut at " + cut + " read less than before", n[0] >= before - 1);
            before = n[0];
            if (cut > all.length / 2) assertTrue("cut at " + cut + ": " + n[0] + " of " + w.lines.size(), n[0] > w.lines.size() / 3 && m.picture(true).steps > 3);
        }
    }

    @Test public void aSharedMapNamesNobody() throws Exception {
        Walk w = new Walk(new PretendHome(1, PretendHome.room(9, 7, 2.5)), 1, 1);
        w.pocket = true;
        w.devices = new String[][]{{"Wi-Fi", "aa:bb:cc:dd:ee:01", "Sample home", "8", "1", "1", "-35"}, {"Bluetooth", "aa:bb:cc:dd:ee:02", "Sam's buds", "7.5", "1.5", "1", "-50"},
                {"Bluetooth", "aa:bb:cc:dd:ee:03", "", "2", "1.5", "1", "-50"}};
        for (int i = 0; i < 3; i++) { w.to(8, 1); w.to(8, 6); w.to(1, 6); w.to(1, 1); }
        java.io.ByteArrayOutputStream file = new java.io.ByteArrayOutputStream(), out = new java.io.ByteArrayOutputStream();
        try (java.io.Writer z = new java.io.OutputStreamWriter(new java.util.zip.GZIPOutputStream(file), "UTF-8")) {
            for (String l : w.lines) z.write(l + "\n");
            z.write("D\t5\tWi-Fi\taa:bb:cc:dd:ee:01"); // cut off
        }
        Lines.nameless(new java.io.ByteArrayInputStream(file.toByteArray()), out);
        String text = out.toString("UTF-8");
        for (String secret : new String[]{"aa:bb", "Sample", "Sam's"}) assertFalse(secret, text.contains(secret));
        assertTrue(text.contains("Wi-Fi 1") || text.contains("Wi-Fi 2") || text.contains("Wi-Fi 3"));
        Mapper m = new Mapper();
        for (String l : text.split("\n")) m.line(l);
        Mapper.Picture a = map(w).picture(true), b = m.picture(true);
        assertEquals(3, b.devices.size());
        assertArrayEquals(a.path, b.path, 0);
        assertEquals(a.signals.keySet(), b.signals.keySet());
    }

    /** A room with things standing in it, walked with the camera from a different start each time. */
    private static Walk furnished(int room, int time) {
        double w = 3.6 + room % 3 * 0.8, d = 5 - room % 2 * 0.9;
        double[][] all = Arrays.copyOf(PretendHome.room(w, d, 2.5), 9);
        java.util.Random r = new java.util.Random(room);
        for (int i = 6; i < 9; i++) {
            double x = r.nextDouble() * (w - 1), y = r.nextDouble() * (d - 1);
            all[i] = new double[]{x, y, 0, x + 0.4 + r.nextDouble() * 0.6, y + 0.4 + r.nextDouble() * 0.6, 0.7 + r.nextDouble()};
        }
        Walk v = new Walk(new PretendHome(room * 10 + time, all), 1 + time * 0.7, 1 + time * 0.6);
        v.camera = true;
        v.turned = room + time * 2;
        for (int i = 0; i < 3; i++) {
            double o = i * 0.35 + time * 0.1;
            v.to(w - 0.6 - o, 0.6 + o); v.sweep(); v.to(w - 0.6 - o, d - 0.7 - o); v.to(0.7 + o, d - 0.7 - o); v.sweep(); v.to(0.7 + o, 0.6 + o);
        }
        return v;
    }

    private static java.io.InputStream file(java.util.List<String> lines) throws Exception {
        java.io.ByteArrayOutputStream file = new java.io.ByteArrayOutputStream();
        try (java.io.Writer z = new java.io.OutputStreamWriter(new java.util.zip.GZIPOutputStream(file), "UTF-8")) { for (String l : lines) z.write(l + "\n"); }
        return new java.io.ByteArrayInputStream(file.toByteArray());
    }

    private static java.util.List<String> joined(java.util.List<String> a, java.util.List<String> b, Same way) throws Exception {
        java.io.StringWriter out = new java.io.StringWriter();
        Lines.join(file(a), out, null);
        Lines.join(file(b), out, way);
        return Arrays.asList(out.toString().split("\n"));
    }

    private static Mapper map(java.util.List<String> lines) {
        Mapper m = new Mapper();
        for (String l : lines) m.line(l);
        return m;
    }

    @Test public void mapsOfOnePlaceMergeAndOthersDoNot() throws Exception {
        int merged = 0;
        Mapper.Picture[] first = new Mapper.Picture[4];
        for (int room = 0; room < 4; room++) {
            Walk a = furnished(room, 0), b = furnished(room, 1), c = furnished(room, 2);
            first[room] = map(a).picture(true);
            Same way = Same.find(first[room], map(b).picture(true));
            assertEquals("turned by", 0, Math.IEEEremainder(way.turn + b.turned - a.turned, 2 * Math.PI), 0.06);
            if (!way.sure()) continue; // a room that looks alike from two sides may be refused, never guessed
            merged++;
            java.util.List<String> ab = joined(a.lines, b.lines, way);
            Mapper m = map(ab);
            Mapper.Picture p = m.picture(true);
            assertEquals(2, p.walks);
            double[] lay = lay(a, m);
            double miss = 0;
            for (double[] t : b.seenAt) {
                double[] q = m.where((long) t[2] + a.ms + 60000), h = home(lay, q[0], q[1]);
                miss += Math.hypot(h[0] - t[0], h[1] - t[1]) / b.seenAt.size();
            }
            assertTrue("second map " + miss + " m off", miss < 0.15);
            assertTrue("walls " + judge(a, m, p.walls)[0], judge(a, m, p.walls)[0] > 0.8);
            Same back = Same.find(map(c).picture(true), p); // a merged map merges again, and still fits together after
            if (!back.sure()) continue;
            Mapper all = map(joined(c.lines, ab, back));
            assertEquals(3, all.picture(false).walks);
            assertTrue("walls of three " + judge(c, all, all.picture(true).walls)[0], judge(c, all, all.picture(true).walls)[0] > 0.8);
        }
        assertTrue("merged only " + merged, merged > 1);
        for (int a = 0; a < 4; a++) for (int b = 0; b < 4; b++) if (a != b) assertFalse(a + " taken for " + b, Same.find(first[a], first[b]).sure());
        System.out.println("rooms merged with themselves: " + merged + " of 4");
    }

    @Test public void walksAddedToEitherMapSurviveAMerge() throws Exception {
        Walk a = furnished(1, 0), b = furnished(1, 0);
        b.lines.add(Mapper.again());
        int from = b.lines.size();
        Walk c = furnished(1, 0);
        b.lines.addAll(c.lines);
        Same way = Same.find(map(a).picture(true), map(b.lines).picture(true));
        Mapper alone = map(b.lines), both = map(joined(a.lines, b.lines, way));
        Mapper.Picture one = alone.picture(true), two = both.picture(true);
        assertEquals(3, two.walks);
        double co = Math.cos(way.turn), si = Math.sin(way.turn), worst = 0;
        int skip = two.path.length - one.path.length;
        for (int i = 0; i < one.path.length; i += 3) {
            double x = way.x + one.path[i] * co - one.path[i + 1] * si, y = way.y + one.path[i] * si + one.path[i + 1] * co;
            worst = Math.max(worst, Math.hypot(two.path[skip + i] - x, two.path[skip + i + 1] - y));
        }
        assertTrue("moved by " + worst, worst < 0.3);
        assertTrue(from > 100);
    }

    @Test public void networksInCommonDecideWhenThereAreNone() {
        Mapper.Picture[] p = new Mapper.Picture[2];
        for (int i = 0; i < 2; i++) {
            Mapper m = map(furnished(1, 0));
            for (int k = 0; k < 6; k++) m.line(Mapper.device(1, Signals.WIFI, "aa:bb:cc:dd:e" + i + ":0" + k, -60, ""));
            p[i] = m.picture(true);
        }
        assertFalse(Same.find(p[0], p[1]).sure());
    }

    @Test public void mapsComeBackFromFiles() throws Exception {
        Walk w = furnished(1, 0);
        w.lines.add(Mapper.device(5, Signals.WIFI, "aa:bb:cc:dd:ee:01", -50, "Sample home"));
        java.io.File f = java.io.File.createTempFile("map", ".gz");
        java.nio.file.Files.copy(file(w.lines), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        java.io.ByteArrayOutputStream text = new java.io.ByteArrayOutputStream(), zip = new java.io.ByteArrayOutputStream();
        Lines.copy(new java.io.FileInputStream(f), text);
        java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(zip);
        z.putNextEntry(new java.util.zip.ZipEntry("map.png")); z.write(new byte[]{1, 2, 3}); z.closeEntry();
        z.putNextEntry(new java.util.zip.ZipEntry("map.txt")); z.write(text.toByteArray()); z.closeEntry();
        z.close();
        float[] path = map(w).picture(false).path;
        for (byte[] from : new byte[][]{java.nio.file.Files.readAllBytes(f.toPath()), text.toByteArray(), zip.toByteArray()}) {
            java.io.ByteArrayOutputStream got = new java.io.ByteArrayOutputStream();
            assertTrue(Lines.bring(new java.io.ByteArrayInputStream(from), got));
            Mapper m = new Mapper();
            Lines.read(new java.io.ByteArrayInputStream(got.toByteArray()), m::line);
            assertArrayEquals(path, m.picture(false).path, 0);
            assertEquals("Sample home", m.picture(true).devices.get(0).name);
        }
        for (byte[] not : new byte[][]{{}, {5}, "hello\nthere".getBytes(), Arrays.copyOf(zip.toByteArray(), 60), {'P', 'K', 3, 4}, {0x1f, (byte) 0x8b, 8}}) {
            boolean took = false;
            try { took = Lines.bring(new java.io.ByteArrayInputStream(not), new java.io.ByteArrayOutputStream()); } catch (java.io.IOException expected) { }
            assertFalse(took);
        }
        assertTrue(f.delete());
    }

    /** Lines have to lie on real walls, and most of the walls have to get one. */
    @Test public void wallsBecomeLines() {
        for (int room = 0; room < 3; room++) {
            Walk w = furnished(room, 0);
            Mapper m = map(w);
            Mapper.Picture p = m.picture(true);
            double[] lay = lay(w, m);
            float[] v = p.room.lines;
            double right = 0, all = 0;
            boolean[] found = new boolean[4];
            for (int i = 0; i < v.length; i += 6) {
                double[] a = home(lay, v[i], v[i + 1]), b = home(lay, v[i + 2], v[i + 3]);
                double length = Math.hypot(a[0] - b[0], a[1] - b[1]);
                for (double f = 0.05; f < 1; f += 0.1) {
                    double x = a[0] + (b[0] - a[0]) * f, y = a[1] + (b[1] - a[1]) * f, best = 9;
                    for (int k = 0; k < w.home.blocks.length; k++) {
                        double[] q = w.home.blocks[k];
                        if (k == 4 || k == 5) continue; // floor and ceiling
                        double d = Math.hypot(Math.max(Math.max(q[0] - x, x - q[3]), 0), Math.max(Math.max(q[1] - y, y - q[4]), 0));
                        if (d < 0.2 && k < 4 && length > 1.2) found[k] = true;
                        best = Math.min(best, d);
                    }
                    all += length / 10;
                    if (best < 0.2) right += length / 10;
                }
            }
            int n = 0;
            for (boolean f : found) if (f) n++;
            System.out.printf("wall lines: %.0f%% on something real, %d of 4 walls found%n", right / all * 100, n);
            assertTrue("lines right " + right / all, right / all > 0.85);
            assertTrue("walls found " + n, n >= 3);
            double turn = Math.IEEEremainder(p.room.along + lay[2], Math.PI / 2);
            assertEquals("direction of the walls", 0, turn, 0.05);
        }
    }

    @Test public void aSpotTellsWhatIsThere() {
        PretendHome h = new PretendHome(1, PretendHome.room(9, 7, 2.5));
        Walk w = new Walk(h, 1, 1);
        w.pocket = true;
        w.devices = new String[][]{{"Wi-Fi", "aa", "Router", "8", "1", "1", "-35"}};
        for (int i = 0; i < 5; i++) { w.to(8, 1); w.to(8, 6); w.to(1, 6); w.to(1, 1); }
        Mapper.Picture p = map(w).picture(true);
        String said = String.join("|", Here.tell(p, p.magnetic[0], p.magnetic[1], p.magnetic[2]));
        assertTrue(said, said.contains("Magnetic\t") && said.contains("Wi-Fi\t-") && said.contains("Walked over\t"));
        assertEquals(0, Here.tell(p, 500, 500, 1).length);
        assertEquals(0, Here.tell(new Mapper.Picture(), 0, 0, 1).length);
    }

    /** The same walk, with a camera that goes wild for a few seconds, is gone for a while, and comes back turned, moved and too high. */
    private static java.util.List<String> lost(Walk w, long at) {
        java.util.List<String> out = new java.util.ArrayList<>();
        double c = Math.cos(0.8), s = Math.sin(0.8);
        for (String l : w.lines) {
            String[] p = l.split("\t", -1);
            long ms = p.length > 1 && p[1].matches("\\d+") ? Long.parseLong(p[1]) : 0;
            if (ms > at + 3000 && ms < at + 9000 && "CG".contains(p[0])) continue;
            if (p[0].equals("C") && ms > at) {
                double x = Double.parseDouble(p[2]), y = Double.parseDouble(p[3]), wild = Math.max(0, 3000 - ms + at) / 1000.0;
                l = ms <= at + 3000 ? Mapper.camera(ms, (float) (x + (3 - wild) * 3), (float) y, Float.parseFloat(p[4]))
                        : Mapper.camera(ms, (float) (x * c - y * s + 4), (float) (x * s + y * c - 1), Float.parseFloat(p[4]) + 0.4f);
            } else if (p[0].equals("G") && ms > at) {
                if (ms <= at + 3000) continue;
                String[] g = p[2].split(" ");
                float[] f = new float[g.length];
                for (int i = 0; i + 2 < g.length; i += 3) {
                    double x = Integer.parseInt(g[i]) / 100.0, y = Integer.parseInt(g[i + 1]) / 100.0;
                    f[i] = (float) (x * c - y * s + 4); f[i + 1] = (float) (x * s + y * c - 1); f[i + 2] = Integer.parseInt(g[i + 2]) / 100f + 0.4f;
                }
                l = Mapper.shape(ms, f);
            }
            out.add(l);
        }
        return out;
    }

    private static Breaks breaks(java.util.List<String> lines) {
        Breaks b = new Breaks();
        for (String l : lines) b.line(l);
        return b;
    }

    @Test public void aWalkComesApartWhereTheCameraGotLost() {
        for (int room = 0; room < 3; room++) {
            Walk w = furnished(room, 0);
            assertEquals("a good walk stays whole", 0, breaks(w.lines).pieces().size());
            long end = 0;
            for (String l : w.lines) if (l.startsWith("C")) end = Long.parseLong(l.split("\t")[1]);
            java.util.List<String> bad = lost(w, end / 2);
            java.util.List<long[]> pieces = breaks(bad).pieces();
            assertEquals(2, pieces.size());
            assertEquals(end / 2.0, pieces.get(0)[1], 2000);
            assertEquals(end / 2.0 + 9000, pieces.get(1)[0], 2000);
            for (long[] piece : pieces) {
                java.util.List<String> part = new java.util.ArrayList<>();
                for (String l : bad) if (Breaks.in(l, piece)) part.add(l);
                Mapper.Picture p = map(part).picture(true);
                assertTrue("size " + p.room.size[0], p.room.size[0] < 6.5);
                assertTrue(p.walls.length > 400);
            }
            Mapper.Picture whole = map(bad).picture(true); // even unsplit, the wild part is no walking and the floor stays level
            float far = 0;
            for (int i = 0; i < whole.path.length; i += 3) far = Math.max(far, Math.max(Math.abs(whole.path[i]), Math.abs(whole.path[i + 1])));
            assertTrue("went " + far, far < 8);
            int low = 0, all = 0;
            for (int i = 2; i < whole.ground.length; i += 3) { all++; if (Math.abs(whole.ground[i]) < 0.15) low++; }
            assertTrue("level floor " + low + " of " + all, low > all * 0.9);
        }
    }

    @Test public void brokenLinesAreSkipped() {
        Mapper m = new Mapper();
        for (String l : new String[]{"", "S", "S\tx\t1\t1", "E\t1\t1\t0\t0\t5\t!!", "M\t1\t1", "W", "D\t1\tWi-Fi\taa\t-40", "Q\t9", "E\t1\t1\t0\t0\t5\tAAAA"}) m.line(l);
        assertEquals(0, m.picture(true).steps);
    }

    @Test public void airPressureCannotSinkAWalkTheCameraCanSee() {
        Mapper m = new Mapper();
        long ms = 0;
        m.line(Mapper.floor(ms, -1.3)); // before the camera has found its place
        for (int i = 0; i < 200; i++) {
            ms += 100;
            m.line(Mapper.camera(ms, i * 0.05f, 0, 0.2f));
            m.line(Mapper.floor(ms, -1.3 - i * 0.07)); // the phone being squeezed: fourteen metres "down"
        }
        for (float z : heights(m.picture(true).path)) assertEquals(0, z, 0.01);

        for (int i = 0; i < 100; i++) { // up the stairs, as the camera sees it
            ms += 100;
            if (i % 6 == 0) m.line(Mapper.step(ms, 0, 0.3));
            m.line(Mapper.camera(ms, 10 + i * 0.05f, 0, 0.2f + i * 0.03f));
        }
        float[] up = heights(m.picture(true).path);
        assertEquals(3, up[up.length - 1], 1.01);
    }

    @Test public void aPhoneLiftedAsAWalkStartsIsNotANewFloor() {
        Mapper m = new Mapper();
        long ms = 0;
        for (int i = 0; i < 100; i++) { // picked up off a low table and carried a little way, no footsteps felt
            ms += 100;
            m.line(Mapper.camera(ms, i * 0.03f, 0, Math.min(1.3f, i * 0.03f)));
        }
        for (int i = 0; i < 100; i++) { // then walked about with it
            ms += 100;
            if (i % 6 == 0) m.line(Mapper.step(ms, 0, 0.3));
            m.line(Mapper.camera(ms, 3 + i * 0.05f, 0, 1.3f));
        }
        for (float z : heights(m.picture(true).path)) assertEquals(0, z, 0.01);
    }

    @Test public void withoutTheCameraAirPressureStillSaysWhichFloor() {
        Mapper m = new Mapper();
        m.line(Mapper.step(500, 0, 0.7));
        m.line(Mapper.floor(1000, 2.8));
        m.line(Mapper.step(1500, 0, 0.7));
        float[] z = heights(m.picture(true).path);
        assertEquals(2.8f, z[z.length - 1], 0.01f);
    }

    private static float[] heights(float[] path) {
        float[] z = new float[path.length / 3];
        for (int i = 0; i < z.length; i++) z[i] = path[i * 3 + 2];
        return z;
    }
}
