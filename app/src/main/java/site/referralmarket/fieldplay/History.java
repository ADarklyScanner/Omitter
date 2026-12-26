package site.referralmarket.fieldplay;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import site.referralmarket.liminalmap.Tags;

/** Every device ever heard, kept on the phone only. */
final class History {
    private static final int LIMIT = 5000;

    private static final class Entry {
        String name = "", first = "", last = "";
        int days;
    }

    private final File file;
    private final Map<String, Entry> entries = new HashMap<>();
    private final Set<String> firstTime = new HashSet<>(); // never heard before this run
    private boolean dirty;
    private final Company company = new Company();
    private final File companyFile;
    private static final int CLOSE_BY = -75; // weaker than this is as likely the house next door

    History(Context context) {
        file = new File(context.getFilesDir(), "devices.tsv");
        companyFile = new File(context.getFilesDir(), "company.tsv");
        try (BufferedReader in = new BufferedReader(new FileReader(companyFile))) {
            for (String line; (line = in.readLine()) != null; ) company.read(line);
        } catch (IOException ignored) { } // none yet
        if (!file.exists()) return;
        try (BufferedReader in = new BufferedReader(new FileReader(file))) {
            for (String line; (line = in.readLine()) != null; ) {
                String[] p = line.split("\t", -1);
                if (p.length < 5) continue;
                Entry e = new Entry();
                e.first = p[1]; e.last = p[2]; e.days = Integer.parseInt(p[3]); e.name = p[4];
                entries.put(p[0], e);
            }
        } catch (IOException | NumberFormatException ignored) { }
    }

    private static String key(Watcher.Device d) { return d.kind + "|" + d.address; }

    private static String today() { return new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date()); }

    void heard(Watcher.Device d) {
        String key = key(d), today = today();
        Entry e = entries.get(key);
        if (e == null) {
            e = new Entry();
            e.first = today;
            entries.put(key, e);
            firstTime.add(key);
        }
        if (!e.last.equals(today)) { e.days++; e.last = today; dirty = true; }
        if (!d.name.isEmpty() && !d.name.equals(e.name)) { e.name = d.name; dirty = true; }
    }

    String note(Watcher.Device d) {
        if (firstTime.remove(key(d))) return "new address"; // said once; after that it has been heard
        Entry e = entries.get(key(d));
        return e == null ? "" : "first heard " + e.first + ", on " + e.days + (e.days == 1 ? " day" : " days");
    }

    private static String with(Watcher.Device d) {
        return d.kind + "|" + (Tags.distinctive(d.name) ? d.name : d.address); // many change address but keep a name
    }

    /** Notes where what is close by right now was heard. now: the clock the devices' times are on. */
    void where(Iterable<Watcher.Device> found, long now, boolean riding) {
        Set<String> networks = new HashSet<>();
        for (Watcher.Device d : found) if (d.kind.equals("Wi-Fi") && now - d.lastSeen < 90_000) networks.add(d.address);
        int place = riding ? -1 : company.place(networks);
        for (Watcher.Device d : found) {
            if (now - d.lastSeen > 90_000 || d.strength < CLOSE_BY) continue;
            company.heard(with(d), place, riding);
            dirty = true;
        }
    }

    boolean goesWithYou(Watcher.Device d) { return company.goesWithYou(with(d)); }

    void save() {
        if (!dirty) return;
        try (PrintWriter out = new PrintWriter(companyFile)) {
            for (String line : company.lines()) out.println(line);
        } catch (IOException ignored) { }
        List<Map.Entry<String, Entry>> all = new ArrayList<>(entries.entrySet());
        all.sort((a, b) -> b.getValue().last.compareTo(a.getValue().last));
        try (PrintWriter out = new PrintWriter(file)) {
            for (int i = 0; i < Math.min(LIMIT, all.size()); i++) {
                Entry e = all.get(i).getValue();
                out.println(all.get(i).getKey() + "\t" + e.first + "\t" + e.last + "\t" + e.days + "\t"
                        + e.name.replace('\t', ' ').replace('\n', ' '));
            }
            dirty = false;
        } catch (IOException ignored) { }
    }

    void clear() {
        entries.clear();
        firstTime.clear();
        company.clear();
        dirty = false;
        file.delete();
        companyFile.delete();
    }
}
