package site.referralmarket.fieldplay;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Presets by group, with favorites. Hold one to add or remove a favorite. */
final class PresetMenu {
    private static final String[] GROUPS = {"Favorites", "Thrift", "Toys", "Haunt", "Fun", "Quiet", "Hearing", "Coil", "Everything"};

    private PresetMenu() { }

    static void show(Activity activity, boolean coil, Consumer<Preset> use) {
        SharedPreferences prefs = activity.getSharedPreferences("app", Activity.MODE_PRIVATE);
        Set<String> favorites = prefs.getStringSet("favorites", new HashSet<>());
        List<String> groups = new ArrayList<>();
        for (String g : GROUPS) {
            if (g.equals("Coil") && !coil) continue; // only when something is plugged in
            if (g.equals("Favorites") && favorites.isEmpty()) continue;
            groups.add(g);
        }
        new AlertDialog.Builder(activity).setTitle(R.string.s_presets)
                .setItems(groups.toArray(new String[0]), (d, i) -> list(activity, groups.get(i), coil, use))
                .show();
    }

    private static void list(Activity activity, String group, boolean coil, Consumer<Preset> use) {
        SharedPreferences prefs = activity.getSharedPreferences("app", Activity.MODE_PRIVATE);
        Set<String> favorites = new HashSet<>(prefs.getStringSet("favorites", new HashSet<>()));
        List<Preset> choices = new ArrayList<>();
        for (Preset p : Preset.ALL) {
            if (group.equals("Favorites") ? favorites.contains(p.name) : p.name.startsWith(group)) choices.add(p);
        }
        String[] names = new String[choices.size()];
        for (int i = 0; i < names.length; i++) names[i] = (group.equals("Favorites") ? choices.get(i).name : choices.get(i).label())
                + (favorites.contains(choices.get(i).name) ? "  ★" : "");
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(group + " (hold to favorite)")
                .setItems(names, (d, i) -> use.accept(choices.get(i)))
                .setNegativeButton(R.string.s_back, (d, w) -> show(activity, coil, use))
                .create();
        dialog.show();
        dialog.getListView().setOnItemLongClickListener((parent, view, i, id) -> {
            String name = choices.get(i).name;
            boolean added = favorites.add(name);
            if (!added) favorites.remove(name);
            prefs.edit().putStringSet("favorites", new HashSet<>(favorites)).apply();
            Toast.makeText(activity, added ? "Added to favorites" : "Removed from favorites", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
            list(activity, group, coil, use);
            return true;
        });
    }
}
