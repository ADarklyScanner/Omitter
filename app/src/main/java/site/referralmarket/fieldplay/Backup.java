package site.referralmarket.fieldplay;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/** Everything the app has saved, as one file that can be put back after a reset or on another phone. */
final class Backup {
    private static final String MARK = "liminal.txt", /* its first name, so older exports still open */ SETTINGS = "settings.tsv", INCOMING = "incoming";
    private static final String[] FILES = {"log.txt", "changes.tsv", "finds.tsv", "devices.tsv", "company.tsv", "tail.tsv"};
    private static final String LABELS = "labels/"; // your names for things
    private static final String THEIRS = "theirs/"; // which recordings and maps came from the other phone
    private static final String CHECKS = "checks/"; // which tests are ticked off
    private static final String[] FOLDERS = {"sessions", "moments", "moments-own", "clips", "minutes", "devices", "summaries"};
    private static final String MAPS = "maps", RECORDS = "records/" /* which map each session went with */, NAMES = "names/"; // maps are added to the ones already here, never put in their place
    // only names the app itself would write, so a file from elsewhere cannot put anything anywhere else
    private static final Pattern FITS = Pattern.compile("(log\\.txt|(changes|finds|devices|company|tail)\\.tsv"
            + "|(sessions|moments|moments-own|minutes|devices)/\\d{1,19}\\.tsv|summaries/\\d{1,19}\\.txt|maps/\\d{1,19}\\.gz|clips/[0-9 .-]{1,40}\\.wav)");
    private static final long MOST = 1L << 30;
    /** Each setting and its kind: b yes or no, i number, s a set of words. */
    private static final Map<String, Character> KINDS = new HashMap<>();
    static {
        KINDS.put("app/keep", 'b');
        KINDS.put("app/auto", 'b');
        KINDS.put("app/sensitivity", 'i');
        KINDS.put("app/favorites", 's');
        KINDS.put("known/keys", 's');
    }

    private Backup() { }

    static void write(Context context, OutputStream out, String version) throws IOException {
        Map<String, Object> settings = new HashMap<>();
        for (String key : KINDS.keySet()) {
            Object value = prefs(context, key).getAll().get(name(key));
            if (value != null) settings.put(key, value);
        }
        for (Map.Entry<String, ?> e : context.getSharedPreferences("names", Context.MODE_PRIVATE).getAll().entrySet()) settings.put(NAMES + e.getKey(), e.getValue());
        for (Map.Entry<String, ?> e : context.getSharedPreferences("records", Context.MODE_PRIVATE).getAll().entrySet()) settings.put(RECORDS + e.getKey(), e.getValue());
        for (Map.Entry<String, ?> e : context.getSharedPreferences("labels", Context.MODE_PRIVATE).getAll().entrySet()) settings.put(LABELS + e.getKey(), e.getValue());
        for (Map.Entry<String, ?> e : context.getSharedPreferences("theirs", Context.MODE_PRIVATE).getAll().entrySet()) settings.put(THEIRS + e.getKey(), e.getValue());
        for (Map.Entry<String, ?> e : context.getSharedPreferences("checks", Context.MODE_PRIVATE).getAll().entrySet()) settings.put(CHECKS + e.getKey(), e.getValue());
        pack(context.getFilesDir(), settings, out, version);
    }

    /** Replaces what is on the phone, but only once the whole file has been read and is sound. */
    static void read(Context context, InputStream in) throws IOException {
        Map<String, Object> settings = unpack(in, context.getFilesDir());
        for (String group : new String[]{"app", "known"}) {
            SharedPreferences.Editor edit = context.getSharedPreferences(group, Context.MODE_PRIVATE).edit().clear();
            for (Map.Entry<String, Object> e : settings.entrySet()) {
                if (!e.getKey().startsWith(group + "/")) continue;
                Object value = e.getValue();
                if (value instanceof Boolean) edit.putBoolean(name(e.getKey()), (Boolean) value);
                else if (value instanceof Integer) edit.putInt(name(e.getKey()), (Integer) value);
                else edit.putStringSet(name(e.getKey()), words(value));
            }
            edit.commit();
        }
        SharedPreferences.Editor names = context.getSharedPreferences("names", Context.MODE_PRIVATE).edit();
        for (Map.Entry<String, Object> e : settings.entrySet()) if (e.getKey().startsWith(NAMES)) names.putString(name(e.getKey()), (String) e.getValue());
        names.commit();
        SharedPreferences.Editor labels = context.getSharedPreferences("labels", Context.MODE_PRIVATE).edit();
        for (Map.Entry<String, Object> e : settings.entrySet()) if (e.getKey().startsWith(LABELS)) labels.putString(name(e.getKey()), (String) e.getValue());
        labels.commit();
        SharedPreferences.Editor theirs = context.getSharedPreferences("theirs", Context.MODE_PRIVATE).edit();
        for (Map.Entry<String, Object> e : settings.entrySet()) if (e.getKey().startsWith(THEIRS)) theirs.putString(name(e.getKey()), (String) e.getValue());
        theirs.commit();
        SharedPreferences.Editor checks = context.getSharedPreferences("checks", Context.MODE_PRIVATE).edit();
        for (Map.Entry<String, Object> e : settings.entrySet()) if (e.getKey().startsWith(CHECKS)) checks.putString(name(e.getKey()), (String) e.getValue());
        checks.commit();
        SharedPreferences.Editor links = context.getSharedPreferences("records", Context.MODE_PRIVATE).edit().clear();
        for (Map.Entry<String, Object> e : settings.entrySet()) if (e.getKey().startsWith(RECORDS)) links.putString(name(e.getKey()), (String) e.getValue());
        links.commit();
    }

    private static SharedPreferences prefs(Context context, String key) {
        return context.getSharedPreferences(key.substring(0, key.indexOf('/')), Context.MODE_PRIVATE);
    }

    private static String name(String key) { return key.substring(key.indexOf('/') + 1); }

    private static Set<String> words(Object value) {
        Set<String> words = new HashSet<>();
        for (Object word : (Set<?>) value) words.add(String.valueOf(word));
        return words;
    }

    static void pack(File root, Map<String, Object> settings, OutputStream out, String version) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            put(zip, MARK, "Omitter " + version + "\n");
            StringBuilder lines = new StringBuilder();
            for (Map.Entry<String, Object> e : settings.entrySet()) {
                if (e.getValue() instanceof Set) {
                    lines.append(e.getKey()).append('\n'); // so that an empty set stays one
                    for (String word : words(e.getValue())) lines.append(e.getKey()).append('\t').append(tidy(word)).append('\n');
                } else {
                    lines.append(e.getKey()).append('\t').append(tidy(String.valueOf(e.getValue()))).append('\n');
                }
            }
            put(zip, SETTINGS, lines.toString());
            for (String file : FILES) add(zip, new File(root, file), file);
            List<String> folders = new ArrayList<>(Arrays.asList(FOLDERS));
            folders.add(MAPS);
            for (String folder : folders) {
                File[] all = new File(root, folder).listFiles();
                if (all != null) for (File f : all) add(zip, f, folder + "/" + f.getName());
            }
        }
    }

    private static String tidy(String word) { return word.replace('\t', ' ').replace('\n', ' ').replace('\r', ' '); }

    private static void put(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private static void add(ZipOutputStream zip, File file, String name) throws IOException {
        if (!file.isFile() || !FITS.matcher(name).matches()) return;
        try (FileInputStream in = new FileInputStream(file)) {
            zip.putNextEntry(new ZipEntry(name));
            byte[] some = new byte[65536];
            for (int n; (n = in.read(some)) > 0; ) zip.write(some, 0, n);
            zip.closeEntry();
        }
    }

    /** Puts the files in place and returns the settings. Anything wrong before that leaves everything as it was. */
    static Map<String, Object> unpack(InputStream from, File root) throws IOException {
        File incoming = new File(root, INCOMING);
        remove(incoming);
        try {
            Map<String, Object> settings = null;
            boolean ours = false;
            long total = 0;
            try (ZipInputStream zip = new ZipInputStream(from)) {
                for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) {
                    String name = entry.getName();
                    if (name.equals(MARK)) ours = true;
                    if (!ours) throw new IOException("not an Omitter export"); // the mark comes first
                    if (name.equals(SETTINGS)) settings = settings(zip);
                    if (!FITS.matcher(name).matches()) continue;
                    File to = new File(incoming, name);
                    if (!to.getParentFile().isDirectory() && !to.getParentFile().mkdirs()) throw new IOException("no room");
                    try (FileOutputStream out = new FileOutputStream(to)) {
                        byte[] some = new byte[65536];
                        for (int n; (n = zip.read(some)) > 0; out.write(some, 0, n)) {
                            if ((total += n) > MOST) throw new IOException("too big");
                        }
                    }
                }
            }
            if (!ours || settings == null) throw new IOException("not an Omitter export");
            for (String[] names : new String[][]{FILES, FOLDERS}) {
                for (String name : names) {
                    File here = new File(root, name), next = new File(incoming, name);
                    remove(here);
                    if (next.exists() && !next.renameTo(here)) throw new IOException("could not write " + name);
                }
            }
            File[] maps = new File(incoming, MAPS).listFiles();
            File here = new File(root, MAPS);
            if (maps != null) {
                here.mkdirs();
                for (File map : maps) if (!map.renameTo(new File(here, map.getName()))) throw new IOException("could not write a map");
            }
            return settings;
        } finally {
            remove(incoming);
        }
    }

    private static Map<String, Object> settings(InputStream in) throws IOException {
        Map<String, Object> settings = new HashMap<>();
        BufferedReader lines = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)); // the zip stays open
        for (String line; (line = lines.readLine()) != null; ) {
            String[] p = line.split("\t", 2);
            if (p[0].matches("names/\\d{1,19}\\.gz") && p.length > 1) { settings.put(p[0], p[1]); continue; }
            if (p[0].matches("records/\\d{1,19}\\.tsv") && p.length > 1 && p[1].matches("\\d{1,19}\\.gz")) { settings.put(p[0], p[1]); continue; }
            if (p[0].startsWith(THEIRS) && p[0].length() < 100 && p.length > 1) { settings.put(p[0], p[1]); continue; }
            if (p[0].startsWith(LABELS) && p[0].length() < 300 && p.length > 1) { settings.put(p[0], p[1]); continue; }
            if (p[0].startsWith(CHECKS) && p[0].length() < 60 && p.length > 1) { settings.put(p[0], p[1]); continue; }
            Character kind = KINDS.get(p[0]);
            if (kind == null) continue;
            if (kind == 's') {
                Set<String> words = settings.containsKey(p[0]) ? words(settings.get(p[0])) : new HashSet<>();
                if (p.length > 1) words.add(p[1]);
                settings.put(p[0], words);
            } else if (p.length > 1 && kind == 'b') {
                settings.put(p[0], Boolean.parseBoolean(p[1]));
            } else if (p.length > 1) {
                try { settings.put(p[0], Integer.parseInt(p[1])); } catch (NumberFormatException ignored) { }
            }
        }
        return settings;
    }

    private static void remove(File file) {
        File[] inside = file.listFiles();
        if (inside != null) for (File f : inside) remove(f);
        file.delete();
    }
}
