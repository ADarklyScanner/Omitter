package site.referralmarket.fieldplay;

import android.app.Activity;
import android.app.AlertDialog;
import android.widget.TextView;
import android.view.View;
import android.text.style.ClickableSpan;
import android.text.method.LinkMovementMethod;
import android.text.Spanned;
import android.text.SpannableStringBuilder;
import android.net.Uri;
import android.content.Intent;
import android.content.ActivityNotFoundException;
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

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import site.referralmarket.liminalmap.Tags;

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
        String yours = label(d), heard = d.name.isEmpty() ? "Unnamed" : d.name, channel = Rules.channel(d.mhz);
        return (yours.isEmpty() ? heard : yours + (d.name.isEmpty() ? "" : " (" + d.name + ")"))
                + (known.has(d) ? " (known)" : history.watching(d) ? " (watching)" : history.goesWithYou(d) ? " (goes where you go)" : "") + "\n" + d.kind + ", " + near
                + " (" + d.strength + " dBm" + (channel.isEmpty() ? "" : ", " + channel) + ")\n" + d.address + ", " + history.note(d);
    }

    String label(Watcher.Device d) { return Tags.label(activity, d.kind, d.address, d.name); }

    /** What you call it, or else what it calls itself, or "" for neither. */
    String called(Watcher.Device d) {
        String yours = label(d);
        return yours.isEmpty() ? d.name : yours;
    }

    private void rename(Watcher.Device device, Runnable after) {
        EditText answer = new EditText(activity);
        answer.setHint(R.string.s_dash_cam);
        answer.setSingleLine(true);
        answer.setText(label(device));
        new AlertDialog.Builder(activity).setTitle(R.string.s_your_name_for_it)
                .setView(answer)
                .setPositiveButton(R.string.s_save, (d, w) -> {
                    String name = answer.getText().toString().trim();
                    Tags.set(activity, device.kind, device.address, device.name, name);
                    if (!name.isEmpty()) { // a thing you can name is a thing you know
                        known.set(device, true);
                        known.save();
                        history.unwatch(device);
                    }
                    after.run();
                })
                .setNegativeButton(R.string.s_cancel, null)
                .show();
    }

    void markKnown(List<Watcher.Device> list) {
        for (Watcher.Device d : list) {
            known.set(d, true);
            history.unwatch(d);
        }
        known.save();
        toast(list.size() + " added to known");
    }

    private List<Watcher.Device> unwatched(List<Watcher.Device> list) {
        List<Watcher.Device> out = new ArrayList<>();
        for (Watcher.Device d : list) if (!history.watching(d)) out.add(d);
        return out;
    }

    private void markAll(List<Watcher.Device> list) {
        markKnown(list);
        for (Watcher.Device d : list) known.inBulk(d, history.places(d));
        known.save();
    }

    private String doubt(Watcher.Device d) {
        if (!known.has(d) || known.confirmed(d)) return null;
        boolean twins = false;
        // Bluetooth only: one Wi-Fi name on many boxes is ordinary. Both must have been around a minute,
        // or a device changing its address would look like two.
        if (d.kind.equals("Bluetooth") && Tags.distinctive(d.name) && steady(d)) {
            for (Watcher.Device other : watcher.found.values()) {
                if (other != d && other.kind.equals(d.kind) && other.name.equals(d.name) && steady(other)
                        && (known.onlyByName(d) || known.onlyByName(other))) twins = true;
            }
        }
        return Doubt.about(known.placesThen(d), history.places(d), twins);
    }

    private static boolean steady(Watcher.Device d) {
        long now = SystemClock.elapsedRealtime();
        return now - d.lastSeen < 20_000 && now - d.firstSeen > 60_000;
    }

    /** Heard now, marked known, and showing a sign the mark may be wrong. */
    List<Watcher.Device> doubtful() {
        List<Watcher.Device> list = new ArrayList<>();
        for (Watcher.Device d : heard()) if (doubt(d) != null) list.add(d);
        return list;
    }

    void showDoubts() {
        List<Watcher.Device> list = doubtful();
        if (list.isEmpty()) { toast(activity.getString(R.string.s_nothing_looks_wrong_now)); return; }
        String[] rows = new String[list.size()];
        for (int i = 0; i < rows.length; i++) {
            Watcher.Device d = list.get(i);
            String name = called(d);
            rows[i] = (name.isEmpty() ? "Unnamed " + d.address : name) + " (" + d.kind + ")\n" + doubt(d) + "\n";
        }
        new AlertDialog.Builder(activity).setTitle(R.string.s_marked_wrong)
                .setItems(rows, (d, i) -> settle(list.get(i)))
                .setPositiveButton(R.string.s_close, null)
                .show();
    }

    private void settle(Watcher.Device device) {
        new AlertDialog.Builder(activity).setTitle(called(device).isEmpty() ? device.address : called(device))
                .setItems(new String[]{"The mark is right", "Unmark it", "Unmark and watch it closely", "Find it"}, (d, which) -> {
                    if (which == 3) { find.accept(device); return; }
                    if (which == 0) known.confirm(device);
                    else known.set(device, false);
                    known.save();
                    if (which == 2) watch(device);
                })
                .show();
    }

    /** Updates while open. Type to narrow it; tap one to find it or mark it. */
    void showAll() {
        if (watcher.found.isEmpty()) { toast(activity.getString(R.string.s_nothing_heard_yet)); return; }
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        EditText search = new EditText(activity);
        search.setHint(R.string.s_search);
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

        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(R.string.s_devices_heard)
                .setView(box)
                .setNeutralButton(R.string.s_mark_all_known, (d, w) -> markAll(unwatched(shown)))
                .setNegativeButton(R.string.s_close, null)
                .create();
        view.setOnItemClickListener((parent, v, position, id) -> {
            Watcher.Device device = shown.get(position);
            boolean is = known.has(device);
            new AlertDialog.Builder(activity).setTitle(row(device))
                    .setItems(new String[]{"Find it", is ? "Not known" : "Mark as known", "Name it",
                            history.watching(device) ? "Stop watching it" : "Watch it closely"}, (d, which) -> {
                        if (which == 0) { dialog.dismiss(); find.accept(device); return; }
                        if (which == 2) { rename(device, fill); return; }
                        if (which == 3) {
                            if (history.watching(device)) history.unwatch(device);
                            else watch(device);
                        } else {
                            known.set(device, !is);
                            known.save();
                            if (!is) history.unwatch(device);
                        }
                        fill.run();
                    })
                    .show();
        });
        dialog.setOnDismissListener(d -> handler.removeCallbacks(tick));
        dialog.show();
    }

    void showNew() {
        List<Watcher.Device> fresh = new ArrayList<>();
        int unnamed = 0, familiar = 0, watched = 0;
        for (Watcher.Device d : heard()) {
            if (known.has(d)) { familiar++; continue; }
            if (history.watching(d)) { watched++; continue; } // already picked out, so not news
            fresh.add(d);
            if (d.name.isEmpty()) unnamed++;
        }
        String rest = familiar + " known" + (watched > 0 ? ", " + watched + " watched" : "");
        if (fresh.isEmpty()) { toast("Nothing new, " + rest); return; }
        fresh.sort((x, y) -> history.goesWithYou(x) != history.goesWithYou(y) ? history.goesWithYou(x) ? -1 : 1
                : x.name.isEmpty() == y.name.isEmpty() ? y.strength - x.strength : x.name.isEmpty() ? 1 : -1);
        String[] rows = new String[fresh.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = row(fresh.get(i));
        new AlertDialog.Builder(activity)
                .setTitle(rows.length + " new" + (unnamed > 0 ? " (" + unnamed + " unnamed), " : ", ") + rest)
                .setItems(rows, (d, i) -> find.accept(fresh.get(i)))
                .setPositiveButton(R.string.s_close, null)
                .setNeutralButton(R.string.s_mark_all_known, (d, w) -> markAll(fresh))
                .setNegativeButton(R.string.s_full_list, (d, w) -> showAll())
                .show();
    }

    /** Heard now, not yet known, and seen wherever you are. */
    List<Watcher.Device> suggested() {
        List<Watcher.Device> list = new ArrayList<>();
        for (Watcher.Device d : heard()) if (!known.has(d) && !history.watching(d) && history.goesWithYou(d)) list.add(d);
        return list;
    }

    /** Tick some, then say they are yours, or have them watched closely. */
    void suggest() {
        List<Watcher.Device> list = suggested();
        if (list.isEmpty()) { toast(activity.getString(R.string.s_nothing_to_suggest)); return; }
        String[] rows = new String[list.size()];
        boolean[] ticked = new boolean[rows.length];
        for (int i = 0; i < rows.length; i++) {
            Watcher.Device d = list.get(i);
            rows[i] = (d.name.isEmpty() ? "Unnamed " + d.address : d.name) + " (" + d.kind + ")";
        }
        Consumer<Consumer<List<Watcher.Device>>> withTicked = use -> {
            List<Watcher.Device> yes = new ArrayList<>();
            for (int i = 0; i < ticked.length; i++) if (ticked[i]) yes.add(list.get(i));
            if (yes.isEmpty()) toast(activity.getString(R.string.s_nothing_was_ticked));
            else use.accept(yes);
        };
        new AlertDialog.Builder(activity).setTitle(R.string.s_yours_these_go_where_you_go)
                .setMultiChoiceItems(rows, ticked, (d, i, on) -> ticked[i] = on)
                .setPositiveButton(R.string.s_mark_known, (d, w) -> withTicked.accept(this::markKnown))
                .setNeutralButton(R.string.s_watch_closer, (d, w) -> withTicked.accept(yes -> {
                    for (Watcher.Device one : yes) watch(one);
                    toast("Watching " + yes.size());
                }))
                .setNegativeButton(R.string.s_cancel, null)
                .show();
    }

    private void watch(Watcher.Device d) {
        String name = called(d);
        history.watch(d, name.isEmpty() ? "Unnamed " + d.kind + " " + d.address : name);
    }

    private static String lasting(long ms) {
        long minutes = ms / 60_000;
        if (minutes < 1) return "under a minute";
        if (minutes < 60) return minutes + " min";
        return minutes / 60 + " h " + minutes % 60 + " min";
    }

    private static String when(long at) { return new SimpleDateFormat("EEE MMM d, h:mm a", Locale.US).format(new Date(at)); }

    private static String times(int n) { return n + (n == 1 ? " time" : " times"); }

    private static String far(double metres) {
        return metres < 305 ? Math.round(metres * 3.281) + " ft" : String.format(Locale.US, "%.1f mi", metres / 1609.34);
    }

    /** Everything being watched, the ones worth a look first. */
    void showWatched() {
        Tail tail = history.tail();
        List<Map.Entry<String, Tail.Watched>> list = new ArrayList<>(tail.watched.entrySet());
        if (list.isEmpty()) { toast(activity.getString(R.string.s_nothing_is_being_watched)); return; }
        list.sort((x, y) -> tail.concerning(x.getValue()) != tail.concerning(y.getValue()) ? tail.concerning(x.getValue()) ? -1 : 1
                : y.getValue().at.size() - x.getValue().at.size());
        String[] rows = new String[list.size()];
        for (int i = 0; i < rows.length; i++) {
            Tail.Watched w = list.get(i).getValue();
            rows[i] = (tail.concerning(w) ? "\u26A0 " : "") + w.name + "\n" + times(w.times) + ", " + lasting(w.ms) + ", " + w.at.size() + (w.at.size() == 1 ? " place" : " places")
                    + "\n" + tail.verdict(w) + "\n"; // a gap, so one doesn't run into the next
        }
        new AlertDialog.Builder(activity).setTitle(R.string.s_watched_closely)
                .setItems(rows, (d, i) -> showOne(list.get(i).getKey()))
                .setPositiveButton(R.string.s_close, null)
                .show();
    }

    private void showOne(String key) {
        Tail tail = history.tail();
        Tail.Watched w = tail.watched.get(key);
        if (w == null) return;
        SpannableStringBuilder said = new SpannableStringBuilder(tail.verdict(w)).append("\n\nWatching since ").append(when(w.since))
                .append("\n").append(times(w.times)).append(", ").append(lasting(w.ms)).append(" in all");
        if (w.road > 0) said.append(", ").append(lasting(w.road)).append(" of it on the move");
        if (w.last > 0) said.append("\nLast heard ").append(when(w.last));
        double wide = tail.spread(w);
        if (wide >= 0) said.append("\nPlaces up to ").append(far(wide)).append(" apart");
        Tail.Spot first = null;
        int n = 0;
        for (Map.Entry<Integer, Tail.Stay> e : w.at.entrySet()) {
            Tail.Spot spot = tail.spots.get(e.getKey());
            said.append("\n\nPlace " + ++n);
            if (spot.located()) {
                said.append(String.format(Locale.US, " (%.4f, %.4f)", spot.lat, spot.lon));
                if (first != null) said.append(", ").append(far(Tail.metres(first.lat, first.lon, spot.lat, spot.lon))).append(" from the first");
                else first = spot;
                said.append("\n");
                int from = said.length(), number = n;
                said.append("Open in maps");
                said.setSpan(new ClickableSpan() {
                    @Override public void onClick(View v) { openMap(spot, number); }
                }, from, said.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            } else said.append(" (told by its Wi-Fi)");
            said.append("\n").append(times(e.getValue().times)).append(", ").append(lasting(e.getValue().ms))
                    .append(", last ").append(when(e.getValue().last));
        }
        AlertDialog.Builder b = new AlertDialog.Builder(activity).setTitle(w.name).setMessage(said)
                .setPositiveButton(R.string.s_close, null)
                .setNegativeButton(R.string.s_stop_watching, (d, x) -> history.unwatch(key));
        for (Watcher.Device d : heard()) {
            if (!history.isKey(d, key)) continue;
            b.setNeutralButton(R.string.s_find_or_mark, (dialog, x) -> new AlertDialog.Builder(activity).setTitle(w.name)
                    .setItems(new String[]{"Find it", "Mark as known"}, (two, which) -> {
                        if (which == 0) find.accept(d);
                        else markKnown(java.util.Collections.singletonList(d));
                    })
                    .show());
            break;
        }
        TextView message = b.show().findViewById(android.R.id.message);
        if (message != null) {
            message.setMovementMethod(LinkMovementMethod.getInstance()); // or the links can't be tapped
            message.setLinkTextColor(Look.GOLD);
        }
    }

    private void openMap(Tail.Spot spot, int number) {
        String at = String.format(Locale.US, "%.6f,%.6f", spot.lat, spot.lon);
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("geo:" + at + "?q=" + at + "(Place " + number + ")")));
        } catch (ActivityNotFoundException e) {
            toast(activity.getString(R.string.s_no_maps_app_on_this_phone));
        }
    }

    void chooseSeek() {
        if (watcher.found.isEmpty()) { toast(activity.getString(R.string.s_nothing_heard_yet)); return; }
        List<Watcher.Device> list = heard();
        // unfamiliar things first, since those are the likely lost ones
        list.sort((x, y) -> known.has(x) == known.has(y) ? y.strength - x.strength : known.has(x) ? 1 : -1);
        String[] rows = new String[list.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = row(list.get(i));
        new AlertDialog.Builder(activity).setTitle(R.string.s_find_which_one)
                .setItems(rows, (d, i) -> find.accept(list.get(i)))
                .show();
    }
}
