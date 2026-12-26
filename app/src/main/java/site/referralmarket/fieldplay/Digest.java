package site.referralmarket.fieldplay;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A recording boiled down to what is worth reading: one finding per reading, all its tests counted together,
 * ranked, with what was set aside and what was missing. No Android in it, so every build checks it.
 * It says what followed what, never why.
 */
final class Digest {
    static final String LINKED = "Linked in this test", UNCLEAR = "Unclear", UNTESTED = "Not tested",
            NO_LINK = "No link found", ONCE = "Did not happen again", IN_STEP = "In time with the outputs";
    static final String MOVED = "(the phone was moved)", OWN = "(probably the phone itself)", RIDING = "(while riding)";
    private static final int TOP = 5;
    private static final List<String> AIRWAVES = Arrays.asList("Bluetooth devices", "Wi-Fi networks", "Strongest Bluetooth",
            "Strongest Wi-Fi", "Cell signal", "GPS satellites");
    private static final long TOGETHER_MS = 2000;

    /** One sudden change. */
    static final class Jump {
        final long at; final String reading; final float from, to;
        boolean own, moved, riding, testing;
        Jump(long at, String reading, float from, float to) { this.at = at; this.reading = reading; this.from = from; this.to = to; }
        boolean clean() { return !own && !moved && !riding && !testing; }
        float size() { return Math.abs(to - from); }
    }

    /** The trials of one reading with one set of outputs, however many times it was tested. */
    private static final class Tried {
        String outputs = "";
        int with, ofWith, without, ofWithout, times;
        boolean linked, own;
    }

    static final class Finding {
        String reading = "", label = UNTESTED, detail = "";
        double score;
        final List<Long> at = new ArrayList<>();
    }

    /** The middle reading of every minute. */
    static final class Minutes {
        String[] names = new String[0];
        final List<Long> at = new ArrayList<>();
        final List<String> activity = new ArrayList<>();
        final List<float[]> values = new ArrayList<>();

        static Minutes read(List<String> lines) {
            Minutes m = new Minutes();
            for (String line : lines) {
                String[] p = line.split("\t", -1);
                if (p.length < 2) continue;
                if (p[0].equals("time")) {
                    if (m.names.length > 0) continue;
                    m.names = new String[p.length - 2];
                    System.arraycopy(p, 2, m.names, 0, m.names.length);
                    continue;
                }
                float[] v = new float[m.names.length];
                try {
                    for (int i = 0; i < v.length; i++) v[i] = i + 2 >= p.length || p[i + 2].isEmpty() ? Float.NaN : Float.parseFloat(p[i + 2]);
                    m.at.add(Long.parseLong(p[0]));
                } catch (NumberFormatException e) {
                    continue;
                }
                m.activity.add(p[1]);
                m.values.add(v);
            }
            return m;
        }

        int column(String reading) {
            for (int i = 0; i < names.length; i++) if (names[i].equals(reading) || names[i].startsWith(reading + " (")) return i;
            return -1;
        }

        /** What the phone was doing at that moment, going by the minute it falls in. */
        String doing(long when) {
            String did = "";
            for (int i = 0; i < at.size() && at.get(i) <= when; i++) did = activity.get(i);
            return did;
        }

        /**
         * How much the reading usually moves from one minute to the next, among minutes spent the same way when
         * there are enough of them: a car's normal is not a table's. NaN when there is too little to say.
         */
        float wobble(int column, String doing) {
            List<Float> alike = steps(column, doing);
            if (alike.size() < 3) alike = steps(column, null);
            if (alike.size() < 3) return Float.NaN;
            Collections.sort(alike);
            return alike.get(alike.size() / 2);
        }

        private List<Float> steps(int column, String doing) {
            List<Float> steps = new ArrayList<>();
            for (int i = 1; i < values.size(); i++) {
                if (doing != null && !(doing.equals(activity.get(i)) && doing.equals(activity.get(i - 1)))) continue;
                float a = values.get(i - 1)[column], b = values.get(i)[column];
                if (!Float.isNaN(a) && !Float.isNaN(b)) steps.add(Math.abs(b - a));
            }
            return steps;
        }
    }

    long from, to;
    String about = "";
    private final Map<String, Map<String, String>> beats = new LinkedHashMap<>(); // reading, then outputs: the latest line's measure
    Minutes minutes = new Minutes();
    final List<Jump> jumps = new ArrayList<>();
    final List<Finding> findings = new ArrayList<>(); // every reading, best first
    final List<long[]> on = new ArrayList<>(); // stretches when something was being put out
    final List<String> missing = new ArrayList<>();
    int marks, own, moved, ridden, duringTests, clean, bluetooth, wifi, named, testedSets;

    private static final Pattern READING = Pattern.compile("^(.+?) (-?\\d+(?:\\.\\d+)?) to (-?\\d+(?:\\.\\d+)?)(?= |$)");
    private static final Pattern PASS = Pattern.compile("^(First pass|Second pass|.+ alone): (\\d+)/(\\d+) with it, (\\d+)/(\\d+) without$");
    private static final Pattern IN_TIME = Pattern.compile("^In time with (.+?): (.+?) by about (.+?) \\((\\d+) cycles of .+?\\)$");
    private static final Pattern MINUTE_OF_NEW = Pattern.compile("(\\d+) (Bluetooth|Wi-Fi)");

    /** sessionLines as the timeline writes them; minutes and devices may be empty, as for older recordings. */
    static Digest of(List<String> sessionLines, List<String> minuteLines, List<String> deviceLines) {
        Digest d = new Digest();
        d.minutes = Minutes.read(minuteLines);
        Map<String, Map<String, Tried>> tests = new LinkedHashMap<>();
        Map<String, String> explained = new LinkedHashMap<>();
        Map<String, Integer> problems = new LinkedHashMap<>();
        long outputSince = 0;
        boolean screenOff = false;
        for (String line : sessionLines) {
            String[] p = line.split("\t", 4);
            if (p.length < 4) continue;
            long at;
            try { at = Long.parseLong(p[0]); } catch (NumberFormatException e) { continue; }
            if (d.from == 0) d.from = at;
            d.to = Math.max(d.to, at);
            String kind = p[1], text = p[3].replace("\\n", "\n");
            switch (kind) {
                case Timeline.OUTPUT:
                case Timeline.TEST:
                    if (text.startsWith("On: ")) { if (outputSince == 0) outputSince = at; }
                    else if (text.equals("Everything off") && outputSince != 0) { d.on.add(new long[]{outputSince, at}); outputSince = 0; }
                    break;
                case Timeline.CHANGE:
                    d.change(at, text);
                    break;
                case Timeline.RESULT:
                    result(text, tests);
                    break;
                case Timeline.YOU:
                    if (text.startsWith("it happened")) d.marks++;
                    else {
                        String[] said = text.split("\n");
                        for (int i = 1; i < said.length; i++) {
                            Matcher m = READING.matcher(said[i]);
                            if (m.find()) explained.put(m.group(1), said[0]);
                        }
                    }
                    break;
                case Timeline.DEVICE:
                    if (deviceLines.isEmpty()) d.heard(text);
                    break;
                case Timeline.INFO:
                    Matcher beat = IN_TIME.matcher(text);
                    if (beat.find()) {
                        Map<String, String> by = d.beats.get(beat.group(2));
                        if (by == null) d.beats.put(beat.group(2), by = new LinkedHashMap<>());
                        by.put(beat.group(1), "about " + beat.group(3) + ", over " + beat.group(4) + " cycles");
                        break;
                    }
                    if (d.about.isEmpty() && text.startsWith("Started watching. ")) d.about = text.substring("Started watching. ".length());
                    int refused = text.indexOf("Not allowed: ");
                    if (refused >= 0) problems.put("Not allowed: " + text.substring(refused + "Not allowed: ".length()), 1);
                    if (text.startsWith("Problem: ") || text.startsWith("Bluetooth would not listen") || text.startsWith("Too hot")) {
                        String what = text.startsWith("Problem: ") ? text.substring("Problem: ".length()) : text;
                        problems.put(what, problems.containsKey(what) ? problems.get(what) + 1 : 1);
                    }
                    if (text.startsWith("Screen off")) screenOff = true;
                    if (text.startsWith("Wi-Fi is off") || text.startsWith("Location is off") || text.startsWith("Bluetooth is off"))
                        problems.put(text + " for part of it", 1);
                    if (text.startsWith("A magnet is close")) problems.put("A magnet was close for part of it", 1);
                    break;
                default:
                    break;
            }
        }
        if (outputSince != 0) d.on.add(new long[]{outputSince, d.to});
        for (String line : deviceLines) d.heard(line);
        for (Map.Entry<String, Integer> e : problems.entrySet())
            d.missing.add(e.getKey() + (e.getValue() > 1 ? " (" + e.getValue() + " times)" : ""));
        if (screenOff) d.missing.add("The screen was off for part of it, when Bluetooth hears less");
        long gap = 0;
        for (int i = 1; i < d.minutes.at.size(); i++) gap += Math.max(0, d.minutes.at.get(i) - d.minutes.at.get(i - 1) - 120_000);
        if (gap > 0) d.missing.add("Nothing was read for about " + Math.round(gap / 60000.0) + " min in the middle");
        d.rank(tests, explained);
        return d;
    }

    private void change(long at, String text) {
        String[] lines = text.split("\n");
        if (lines.length < 2) return;
        Matcher m = READING.matcher(lines[1]);
        if (!m.find()) return;
        Jump j = new Jump(at, m.group(1), Float.parseFloat(m.group(2)), Float.parseFloat(m.group(3)));
        j.own = text.contains(OWN);
        j.moved = text.contains(MOVED);
        j.riding = text.contains(RIDING);
        j.testing = text.contains("\nDuring a test: ");
        jumps.add(j);
        if (j.testing) duringTests++;
        else if (j.own) own++;
        else if (j.riding) ridden++;
        else if (j.moved) moved++;
        else clean++;
    }

    /** A device line names one device; a minute's summary counts many at once. */
    private void heard(String line) {
        if (line.startsWith("New in the last minute: ")) {
            Matcher m = MINUTE_OF_NEW.matcher(line);
            while (m.find()) {
                if (m.group(2).equals("Wi-Fi")) wifi += Integer.parseInt(m.group(1)); else bluetooth += Integer.parseInt(m.group(1));
            }
            return;
        }
        if (!line.startsWith("Heard ")) return;
        if (line.startsWith("Heard Wi-Fi")) wifi++; else bluetooth++;
        if (!line.matches("Heard [^:]+: (Unnamed|Bluetooth \\d+|Wi-Fi \\d+|device \\d+) .*")) named++;
    }

    private static void result(String text, Map<String, Map<String, Tried>> tests) {
        int looking = text.indexOf("Looking for: ");
        if (looking < 0) return;
        String[] lines = text.substring(looking).split("\n");
        String reading = lines[0].substring("Looking for: ".length()).trim();
        boolean own = text.contains("Could be the phone itself");
        boolean linked = text.substring(0, looking).contains("Linked: ");
        Tried t = null;
        for (int i = 1; i < lines.length; i++) {
            Matcher m = PASS.matcher(lines[i].trim());
            if (!m.matches()) continue;
            boolean alone = m.group(1).endsWith(" alone");
            if (alone || m.group(1).equals("First pass")) {
                String outputs = i + 1 < lines.length ? lines[i + 1].trim() : "";
                int bracket = outputs.indexOf(" (");
                if (bracket >= 0) outputs = outputs.substring(0, bracket);
                Map<String, Tried> sets = tests.get(reading);
                if (sets == null) tests.put(reading, sets = new LinkedHashMap<>());
                t = sets.get(outputs);
                if (t == null) sets.put(outputs, t = new Tried());
                t.outputs = outputs;
                if (!alone || t.times == 0) t.times++;
                t.linked |= alone ? Rules.alone(Integer.parseInt(m.group(2)), Integer.parseInt(m.group(4)), Integer.parseInt(m.group(3))) : linked;
                t.own |= own;
            }
            if (t == null) continue;
            t.with += Integer.parseInt(m.group(2));
            t.ofWith += Integer.parseInt(m.group(3));
            t.without += Integer.parseInt(m.group(4));
            t.ofWithout += Integer.parseInt(m.group(5));
        }
    }

    /** The chance of at least this many "with it" hits if the outputs made no difference (Fisher's exact test). */
    static double chance(int with, int ofWith, int without, int ofWithout) {
        int hits = with + without, all = ofWith + ofWithout;
        double p = 0;
        for (int k = with; k <= Math.min(hits, ofWith); k++) {
            if (hits - k > ofWithout) continue;
            p += Math.exp(choose(ofWith, k) + choose(ofWithout, hits - k) - choose(all, hits));
        }
        return Math.min(1, p);
    }

    private static double choose(int n, int k) {
        double log = 0;
        for (int i = 1; i <= k; i++) log += Math.log((n - k + i) / (double) i);
        return log;
    }

    private static String label(Tried t) {
        if (t.linked) return LINKED;
        if (t.with == 0 && t.without == 0) return ONCE;
        double more = t.with - t.without * (t.ofWith / (double) Math.max(1, t.ofWithout));
        return more >= 2 && chance(t.with, t.ofWith, t.without, t.ofWithout) < 0.3 ? UNCLEAR : NO_LINK;
    }

    private static double score(Tried t) {
        double sure = 3 * (1 - chance(t.with, t.ofWith, t.without, t.ofWithout));
        switch (label(t)) {
            case LINKED: return 20 + sure;
            case UNCLEAR: return 6 + sure;
            case ONCE: return -1;
            default: return -2;
        }
    }

    private boolean anythingOn(long at) {
        for (long[] o : on) if (at >= o[0] && at <= o[1] + 10_000) return true;
        return false;
    }

    private static String clock(long at) { return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(at)); }

    private static String times(int n) { return n == 1 ? "once" : n + " times"; }

    private void rank(Map<String, Map<String, Tried>> tests, Map<String, String> explained) {
        Map<String, List<Jump>> byReading = new LinkedHashMap<>();
        for (Jump j : jumps) {
            if (!j.clean()) continue;
            List<Jump> list = byReading.get(j.reading);
            if (list == null) byReading.put(j.reading, list = new ArrayList<>());
            list.add(j);
        }
        for (String reading : tests.keySet()) if (!byReading.containsKey(reading)) byReading.put(reading, new ArrayList<>());
        for (String reading : beats.keySet()) if (!byReading.containsKey(reading)) byReading.put(reading, new ArrayList<>());
        for (Map.Entry<String, List<Jump>> e : byReading.entrySet()) {
            Finding f = new Finding();
            f.reading = e.getKey();
            List<Jump> seen = e.getValue();
            StringBuilder detail = new StringBuilder();
            Jump biggest = null;
            int quiet = 0;
            for (Jump j : seen) {
                f.at.add(j.at);
                if (biggest == null || j.size() > biggest.size()) biggest = j;
                if (!anythingOn(j.at)) quiet++;
            }
            double size = 0;
            if (biggest != null) {
                detail.append("Changed ").append(times(seen.size())).append(". Biggest: ")
                        .append(Rules.change(biggest.from, biggest.to)).append(" at ").append(clock(biggest.at));
                int column = minutes.column(f.reading);
                float usual = column < 0 ? Float.NaN : minutes.wobble(column, minutes.doing(biggest.at));
                if (usual > 0) size = Math.min(1, biggest.size() / usual / 10);
            }
            Tried best = null;
            Map<String, Tried> sets = tests.get(f.reading);
            if (sets != null) {
                testedSets += sets.size();
                for (Tried t : sets.values()) if (best == null || score(t) > score(best)) best = t;
            }
            if (best != null) {
                f.label = label(best);
                f.score = score(best) + (best.with > best.without ? size : 0);
                if (detail.length() > 0) detail.append('\n');
                detail.append("Tested ").append(times(best.times)).append(" with ").append(best.outputs.isEmpty() ? "the outputs" : best.outputs)
                        .append(": ").append(best.with).append(" of ").append(best.ofWith).append(" with it, ")
                        .append(best.without).append(" of ").append(best.ofWithout).append(" without");
                if (sets.size() > 1) detail.append("\nAlso tried with other outputs");
                if (best.own) {
                    detail.append("\nThe phone can do this to itself");
                    f.score = Math.min(f.score, -0.5);
                }
            } else if (!seen.isEmpty()) {
                if (quiet == seen.size()) {
                    f.score = seen.size() > 1 ? 2 + Math.min(seen.size(), 10) / 10.0 + size : size - 0.5;
                    detail.append("\nNothing was being put out");
                } else {
                    f.score = 1 + Math.min(seen.size(), 10) / 10.0 + size - (seen.size() > 1 ? 0 : 1.5);
                    if (quiet > 0) detail.append("\n").append(quiet).append(" of them with nothing being put out");
                }
            }
            Map<String, String> kept = beats.get(f.reading);
            if (kept != null) {
                boolean itself = true;
                for (Map.Entry<String, String> by : kept.entrySet()) {
                    detail.append(detail.length() > 0 ? "\n" : "").append("Kept time with ").append(by.getKey()).append(": ").append(by.getValue());
                    itself &= Rules.self(f.reading, mask(by.getKey()));
                }
                if (itself) detail.append("\nThe phone can do this to itself");
                else if (!f.label.equals(LINKED)) {
                    f.label = IN_STEP;
                    f.score = Math.max(f.score, 0) + 9;
                }
            }
            // radio and battery readings wander all day on their own, so untested they rank under the rest
            if (best == null && f.reading.startsWith("Battery ")) f.score = -1;
            else if (best == null && AIRWAVES.contains(f.reading)) f.score -= 2;
            if (explained.containsKey(f.reading)) {
                detail.append("\nYou said: ").append(explained.get(f.reading));
                f.score -= 3;
            }
            f.detail = detail.toString();
            findings.add(f);
        }
        Collections.sort(findings, (a, b) -> a.score != b.score ? Double.compare(b.score, a.score) : a.reading.compareTo(b.reading));
    }

    /** Config's names for outputs, "a + b", back to bits. */
    private static int mask(String names) {
        int mask = 0;
        for (String name : names.split(" \\+ ")) {
            for (int i = 0; i < Config.NAMES.length; i++) if (Config.NAMES[i].equals(name)) mask |= 1 << i;
        }
        return mask;
    }

    List<Finding> top() {
        List<Finding> top = new ArrayList<>();
        for (Finding f : findings) if (f.score > 0 && top.size() < TOP) top.add(f);
        return top;
    }

    private static String count(int n, String one) { return n + " " + one + (n == 1 ? "" : "s"); }

    private String length() {
        long min = Math.round((to - from) / 60000.0);
        String when = new SimpleDateFormat("MMM d, HH:mm", Locale.US).format(new Date(from));
        StringBuilder b = new StringBuilder(when).append(", ").append(min < 1 ? "under a minute" : min + " min");
        Map<String, Integer> did = new LinkedHashMap<>();
        for (String a : minutes.activity) did.put(a, did.containsKey(a) ? did.get(a) + 1 : 1);
        if (did.size() == 1) b.append(", ").append(did.keySet().iterator().next());
        else if (!did.isEmpty()) {
            String gap = " (";
            for (Map.Entry<String, Integer> e : did.entrySet()) { b.append(gap).append(e.getKey()).append(' ').append(e.getValue()).append(" min"); gap = ", "; }
            b.append(')');
        }
        return b.toString();
    }

    /** The session in a few lines. */
    String card() {
        StringBuilder b = new StringBuilder(length()).append('\n');
        List<Finding> top = top();
        if (top.isEmpty()) b.append("\nNothing stood out.\n");
        boolean weak = false;
        for (int i = 0; i < top.size(); i++) {
            Finding f = top.get(i);
            weak |= f.label.equals(UNCLEAR);
            b.append('\n').append(i + 1).append(". ").append(f.reading).append(": ").append(f.label.toLowerCase(Locale.US))
                    .append('\n').append(f.detail).append('\n');
        }
        if (weak && testedSets >= 5)
            b.append('\n').append(testedSets).append(" things were tested. With that many, a weak result can turn up by luck.\n");
        StringBuilder once = new StringBuilder();
        for (Finding f : findings) {
            if (!f.label.equals(UNTESTED) || f.score > 0 || f.at.isEmpty() || beats.containsKey(f.reading) || f.reading.startsWith("Battery ") || AIRWAVES.contains(f.reading)) continue;
            once.append(once.length() == 0 ? "" : ", ").append(f.reading);
        }
        if (once.length() > 0) b.append("\nAlso changed, not tested: ").append(once).append('\n');
        StringBuilder ruled = new StringBuilder();
        for (Finding f : findings) if (f.label.equals(NO_LINK) || f.label.equals(ONCE)) ruled.append(ruled.length() == 0 ? "" : ", ").append(f.reading);
        if (ruled.length() > 0) b.append("\nTested, no link found: ").append(ruled).append('\n');
        b.append('\n').append(count(jumps.size(), "change"));
        if (own > 0) b.append("\n  ").append(own).append(" probably the phone itself");
        if (moved > 0) b.append("\n  ").append(moved).append(" while the phone was being moved");
        if (ridden > 0) b.append("\n  ").append(ridden).append(" while riding");
        if (duringTests > 0) b.append("\n  ").append(duringTests).append(" during tests");
        if (own + moved + ridden + duringTests > 0) b.append("\n  ").append(clean).append(" others");
        if (marks > 0) b.append('\n').append(count(marks, "mark")).append(" by you");
        if (bluetooth + wifi > 0) b.append("\nHeard ").append(count(bluetooth, "Bluetooth signal")).append(" and ")
                .append(count(wifi, "Wi-Fi signal")).append(named > 0 ? ", " + named + " with names" : "");
        if (!missing.isEmpty()) {
            b.append("\n\nMissing or limited:");
            for (String m : missing) b.append("\n  ").append(m);
        }
        return b.toString();
    }

    private static final String MINUTES = "== Minute by minute", CHANGES = "== Changes";

    /** Small enough to send anywhere: the card, the minutes, and every change on one line each. */
    String export() {
        StringBuilder b = new StringBuilder("Omitter summary\n").append(about).append('\n').append(card()).append("\n\n").append(MINUTES).append('\n');
        b.append("time\tactivity");
        for (String name : minutes.names) b.append('\t').append(name);
        b.append('\n');
        for (int i = 0; i < minutes.at.size(); i++) {
            b.append(minutes.at.get(i)).append('\t').append(minutes.activity.get(i));
            for (float v : minutes.values.get(i)) b.append('\t').append(Float.isNaN(v) ? "" : Rules.number(v));
            b.append('\n');
        }
        b.append(CHANGES).append('\t').append(from).append('\t').append(to).append('\n');
        for (Jump j : jumps) {
            b.append(j.at).append('\t').append(j.reading).append('\t').append(j.from).append('\t').append(j.to).append('\t')
                    .append(j.testing ? "test" : j.own ? "itself" : j.riding ? "riding" : j.moved ? "moved" : "").append('\n');
        }
        return b.toString();
    }

    /**
     * Which changes this phone and another saw together: the same reading, within two seconds, the same way and
     * about the same size, set against how often that would happen by luck. Null if the file is not a summary.
     */
    String compare(String other) {
        String[] lines = other.split("\n");
        List<Jump> theirs = new ArrayList<>();
        long theirFrom = 0, theirTo = 0;
        boolean in = false;
        for (String line : lines) {
            String[] p = line.split("\t", -1);
            if (p[0].equals(CHANGES) && p.length >= 3) {
                in = true;
                try { theirFrom = Long.parseLong(p[1]); theirTo = Long.parseLong(p[2].trim()); } catch (NumberFormatException e) { return null; }
                continue;
            }
            if (!in || p.length < 5) continue;
            try {
                Jump j = new Jump(Long.parseLong(p[0]), p[1], Float.parseFloat(p[2]), Float.parseFloat(p[3]));
                if (p[4].trim().isEmpty()) theirs.add(j);
            } catch (NumberFormatException ignored) { }
        }
        if (!in) return null;
        long start = Math.max(from, theirFrom), end = Math.min(to, theirTo);
        if (end - start < 10_000) return "These two recordings were not made at the same time.";
        Map<String, List<Jump>> mine = new LinkedHashMap<>(), their = new LinkedHashMap<>();
        for (Jump j : jumps) if (j.clean() && j.at >= start && j.at <= end) add(mine, j);
        for (Jump j : theirs) if (j.at >= start && j.at <= end) add(their, j);
        StringBuilder b = new StringBuilder("Both were recording for ").append(Math.max(1, Math.round((end - start) / 60000.0))).append(" min.\n");
        int told = 0;
        for (Map.Entry<String, List<Jump>> e : mine.entrySet()) {
            List<Jump> there = their.get(e.getKey());
            if (there == null) continue;
            boolean[] used = new boolean[there.size()];
            int together = 0;
            for (Jump a : e.getValue()) {
                for (int i = 0; i < there.size(); i++) {
                    Jump c = there.get(i);
                    if (used[i] || Math.abs(a.at - c.at) > TOGETHER_MS || (a.to > a.from) != (c.to > c.from)) continue;
                    if (Math.max(a.size(), c.size()) > 1.5f * Math.min(a.size(), c.size())) continue;
                    used[i] = true;
                    together++;
                    break;
                }
            }
            if (together == 0) continue;
            told++;
            double luck = e.getValue().size() * (double) there.size() * Math.min(1, 2.0 * TOGETHER_MS / (end - start));
            b.append('\n').append(e.getKey()).append(": ").append(together).append(" together. Luck alone would give about ")
                    .append(String.format(Locale.US, "%.1f", luck)).append('.')
                    .append(together >= 2 && beyond(together, luck) < 0.01 ? " More than luck." : " Could be luck.");
        }
        if (told == 0) b.append("\nNo change happened on both phones at the same time and about the same size.");
        return b.toString();
    }

    private static void add(Map<String, List<Jump>> map, Jump j) {
        List<Jump> list = map.get(j.reading);
        if (list == null) map.put(j.reading, list = new ArrayList<>());
        list.add(j);
    }

    /** The chance of at least this many when this many are expected (Poisson). */
    private static double beyond(int seen, double expected) {
        double term = Math.exp(-expected), below = 0;
        for (int k = 0; k < seen; k++) {
            below += term;
            term *= expected / (k + 1);
        }
        return Math.max(0, 1 - below);
    }
}
