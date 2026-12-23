package site.referralmarket.fieldplay;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Editable;
import android.text.TextWatcher;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/** The lists of devices: everything heard (live), what is new, and which one to find. */
final class DeviceScreens {
    private final Activity activity;
    private final Watcher watcher;
    private final Known known;
    private final History history;
    private final Consumer<Watcher.Device> find;
    private final Handler handler = new Handler(Looper.getMainLooper());

    DeviceScreens(Activity activity, Watcher watcher, Known known, History history, Consumer<Watcher.Device> find) {
        this.activity = activity;
        this.watcher = watcher;
        this.known = known;
        this.history = history;
        this.find = find;
    }

    private void toast(String message) { Toast.makeText(activity, message, Toast.LENGTH_SHORT).show(); }

    List<Watcher.Device> heard() {
        List<Watcher.Device> list = new ArrayList<>(watcher.found.values());
        list.sort((x, y) -> y.strength - x.strength);
        return list;
    }

    private String row(Watcher.Device d) {
        String near = d.strength > -55 ? "very strong" : d.strength > -70 ? "strong" : d.strength > -85 ? "weak" : "faint";
        return (d.name.isEmpty() ? "Unnamed" : d.name) + (known.has(d) ? " (known)" : "") + "\n" + d.kind + ", " + near
                + " (" + d.strength + " dBm)\n" + d.address + ", " + history.note(d);
    }

    void markKnown(List<Watcher.Device> list) {
        for (Watcher.Device d : list) known.set(d, true);
        known.save();
        toast(list.size() + " added to known");
    }

    /** Updates while open. Type to narrow it; tap one to find it or mark it. */
    void showAll() {
        if (watcher.found.isEmpty()) { toast("Nothing heard yet"); return; }
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText search = new EditText(activity);
        search.setHint("Search");
        search.setSingleLine(true);
        box.addView(search);
        ListView view = new ListView(activity);
        box.addView(view, new LinearLayout.LayoutParams(-1, 0, 1));
        List<Watcher.Device> shown = new ArrayList<>();
        List<String> written = new ArrayList<>();
        ArrayAdapter<String> rows = new ArrayAdapter<>(activity, android.R.layout.simple_list_item_1, new ArrayList<>());
        view.setAdapter(rows);

        Runnable fill = () -> {
            String want = search.getText().toString().toLowerCase(Locale.US);
            List<Watcher.Device> fits = new ArrayList<>();
            List<String> text = new ArrayList<>();
            for (Watcher.Device d : heard()) {
                String line = row(d);
                if (line.toLowerCase(Locale.US).contains(want)) { fits.add(d); text.add(line); }
            }
            if (fits.equals(shown) && text.equals(written)) return; // redrawing would swallow a tap
            shown.clear();
            shown.addAll(fits);
            written.clear();
            written.addAll(text);
            rows.setNotifyOnChange(false);
            rows.clear();
            rows.addAll(text);
            rows.notifyDataSetChanged();
        };
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { fill.run(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        // refreshes slowly so a row does not jump away under a finger
        long[] touched = {0};
        view.setOnTouchListener((v, e) -> { touched[0] = SystemClock.elapsedRealtime(); return false; });
        Runnable tick = new Runnable() {
            @Override public void run() { if (SystemClock.elapsedRealtime() - touched[0] > 2000) fill.run(); handler.postDelayed(this, 4000); }
        };
        tick.run();

        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("Devices heard")
                .setView(box)
                .setNeutralButton("Mark all known", (d, w) -> markKnown(new ArrayList<>(shown)))
                .setNegativeButton("Close", null)
                .create();
        view.setOnItemClickListener((parent, v, position, id) -> {
            Watcher.Device device = shown.get(position);
            boolean is = known.has(device);
            new AlertDialog.Builder(activity).setTitle(row(device))
                    .setItems(new String[]{"Find it", is ? "Not known" : "Mark as known"}, (d, which) -> {
                        if (which == 0) { dialog.dismiss(); find.accept(device); return; }
                        known.set(device, !is);
                        known.save();
                        fill.run();
                    })
                    .show();
        });
        dialog.setOnDismissListener(d -> handler.removeCallbacks(tick));
        dialog.show();
    }

    void showNew() {
        List<Watcher.Device> fresh = new ArrayList<>();
        int unnamed = 0, familiar = 0;
        for (Watcher.Device d : heard()) {
            if (known.has(d)) { familiar++; continue; }
            fresh.add(d);
            if (d.name.isEmpty()) unnamed++;
        }
        if (fresh.isEmpty()) { toast("Nothing new, " + familiar + " known"); return; }
        fresh.sort((x, y) -> x.name.isEmpty() == y.name.isEmpty() ? y.strength - x.strength : x.name.isEmpty() ? 1 : -1);
        String[] rows = new String[fresh.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = row(fresh.get(i));
        new AlertDialog.Builder(activity)
                .setTitle(rows.length + " new" + (unnamed > 0 ? " (" + unnamed + " unnamed), " : ", ") + familiar + " known")
                .setItems(rows, (d, i) -> find.accept(fresh.get(i)))
                .setPositiveButton("Close", null)
                .setNeutralButton("Mark all known", (d, w) -> markKnown(fresh))
                .setNegativeButton("Full list", (d, w) -> showAll())
                .show();
    }

    void chooseSeek() {
        if (watcher.found.isEmpty()) { toast("Nothing heard yet"); return; }
        List<Watcher.Device> list = heard();
        // unfamiliar things first, since those are the likely lost ones
        list.sort((x, y) -> known.has(x) == known.has(y) ? y.strength - x.strength : known.has(x) ? 1 : -1);
        String[] rows = new String[list.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = row(list.get(i));
        new AlertDialog.Builder(activity).setTitle("Find which one?")
                .setItems(rows, (d, i) -> find.accept(list.get(i)))
                .show();
    }
}
