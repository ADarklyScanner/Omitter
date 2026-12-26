package site.referralmarket.liminalmap;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Names you have given to devices, and what your other phone calls itself, so both the lists and the maps can
 * say so. Kept on this phone only.
 */
public final class Tags {
    public static final String OTHER_PHONE = "Your other phone";

    private Tags() { }

    private static SharedPreferences kept(Context c) { return c.getSharedPreferences("labels", Context.MODE_PRIVATE); }

    /** A broadcast name that is its own, so it still counts after the address changes. Trackers never are. */
    public static boolean distinctive(String name) {
        if (name == null || name.length() < 4) return false;
        String n = name.toLowerCase(java.util.Locale.US);
        return !n.contains("tile") && !n.contains("tag");
    }

    /** Link messages are short, so the other phone's name arrives cut to this. */
    public static final int SENT = 17;

    static boolean sameName(String sent, String heard) {
        if (sent == null || heard == null || sent.isEmpty()) return false;
        return sent.length() >= SENT ? heard.startsWith(sent) : heard.equals(sent) || heard.startsWith(sent + " ");
    }

    /** What you call it, or "" if nothing. */
    public static String label(Context c, String kind, String address, String name) {
        SharedPreferences kept = kept(c);
        String label = kept.getString("A|" + kind + "|" + address, "");
        if (label.isEmpty() && distinctive(name)) label = kept.getString("N|" + kind + "|" + name, "");
        if (!label.isEmpty()) return label;
        // your other phone by its name, or its hotspot, which is usually called after it
        for (String key : new String[]{"name", "hotspot"}) {
            if (sameName(kept.getString("other-" + key, ""), name)) return OTHER_PHONE + (kind.equals("Wi-Fi") ? "'s hotspot" : "");
        }
        return "";
    }

    /** An empty label takes the name away again. */
    public static void set(Context c, String kind, String address, String name, String label) {
        SharedPreferences.Editor edit = kept(c).edit();
        String clean = label.replaceAll("[\\t\\r\\n]", " ").trim();
        if (clean.isEmpty()) {
            edit.remove("A|" + kind + "|" + address);
            if (distinctive(name)) edit.remove("N|" + kind + "|" + name);
        } else {
            edit.putString("A|" + kind + "|" + address, clean);
            if (distinctive(name)) edit.putString("N|" + kind + "|" + name, clean);
        }
        edit.apply();
    }

    /** What the linked phone said about itself: its "name", or the "hotspot" it has just started. */
    static void other(Context c, String what, String name) {
        kept(c).edit().putString("other-" + what, name).apply();
    }

    public static void forget(Context c) { kept(c).edit().clear().apply(); }
}
