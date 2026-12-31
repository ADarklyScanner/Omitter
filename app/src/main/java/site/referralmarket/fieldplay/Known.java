package site.referralmarket.fieldplay;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/** Things the person has said are theirs or expected. Kept on the phone only. */
final class Known {
    private final SharedPreferences prefs;
    private final Set<String> keys;

    Known(Context context) {
        prefs = context.getSharedPreferences("known", Context.MODE_PRIVATE);
        keys = new HashSet<>(prefs.getStringSet("keys", new HashSet<>()));
    }

    private static String byAddress(Watcher.Device d) { return "D|" + d.kind + "|" + d.address; }

    /** Many Bluetooth devices change address, so a distinctive name also counts.
     *  Trackers are left out so that a stranger's Tile is never hidden by yours. */
    private static String byName(Watcher.Device d) {
        boolean usable = d.name.length() >= 4 && !d.name.toLowerCase().contains("tile")
                && !d.name.toLowerCase().contains("tag");
        return usable ? "N|" + d.kind + "|" + d.name : null;
    }

    boolean has(Watcher.Device d) {
        String name = byName(d);
        return keys.contains(byAddress(d)) || (name != null && keys.contains(name))
                || (!d.trait.isEmpty() && keys.contains("T|" + d.trait));
    }

    private static String which(Watcher.Device d) { return d.kind + "|" + d.address; }

    /** Marked along with a whole list, having been at this many places. */
    void inBulk(Watcher.Device d, int places) {
        forgetHow(d);
        keys.add("B|" + which(d) + "|" + places);
    }

    /** How many places it had been at when marked with a list, or -1 if it was picked by itself. */
    int placesThen(Watcher.Device d) {
        String start = "B|" + which(d) + "|";
        for (String key : keys) if (key.startsWith(start)) return Integer.parseInt(key.substring(start.length()));
        return -1;
    }

    /** The person looked and says the mark is right, so it isn't questioned again. */
    void confirm(Watcher.Device d) {
        forgetHow(d);
        keys.add("R|" + which(d));
        keys.add(byAddress(d));
    }

    boolean confirmed(Watcher.Device d) { return keys.contains("R|" + which(d)); }

    /** Whether only its name, not its address, says it is one that was marked. */
    boolean onlyByName(Watcher.Device d) {
        String name = byName(d);
        return !keys.contains(byAddress(d)) && name != null && keys.contains(name);
    }

    private void forgetHow(Watcher.Device d) {
        String start = "B|" + which(d) + "|";
        keys.removeIf(key -> key.startsWith(start) || key.equals("R|" + which(d)));
    }

    void set(Watcher.Device d, boolean known) {
        forgetHow(d);
        String name = byName(d);
        if (known) {
            keys.add(byAddress(d));
            if (name != null) keys.add(name);
            if (!d.trait.isEmpty()) keys.add("T|" + d.trait);
        } else {
            keys.remove("T|" + d.trait);
            keys.remove(byAddress(d));
            if (name != null) keys.remove(name);
        }
    }

    boolean hasEffect(String effect) { return keys.contains("E|" + effect); }

    void addEffect(String effect) { keys.add("E|" + effect); }

    void clear() { keys.clear(); save(); }

    void save() { prefs.edit().putStringSet("keys", new HashSet<>(keys)).apply(); }
}
