package site.referralmarket.liminalmap;

import site.referralmarket.fieldplay.R;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Things that can only be tried by hand, each ticked off once. The ticks and when they were made go out with Share everything. */
public final class Checks {
    private static final String KEPT = "checks";
    /** name it is kept under, what the list says, how to do it */
    private static final String[][] ALL = {
            {"backup", "Back up, then restore", "More, Back up. Then More, Restore, and pick that file. Your maps and recordings should still be there."},
            {"big", "Big walk with the camera", "Somewhere large, camera on. Walk it as you normally would."},
            {"turn", "Turn in place, then a corner", "In one walk, turn right around a few times on one spot, then walk around a corner. Only the corner should add to the path."},
            {"wall", "A wall in another room", "Measure across to a wall with a tape, then map it and tap it with the phone."},
            {"apart", "Two phones, measured apart", "Sync the second phone and try about 3, 10 and 16 ft, measured. Check that files arrive on both."},
            {"merge", "Merge two walks", "Walk one room twice and merge them from Saved. Then try two rooms that look alike: it should refuse."},
            {"close", "Close look", "On Devices, point at one thing from about 3 ft and 10 ft, straight on and at an angle."},
            {"hum", "Hum beside a lamp cord", "Walk past a lamp cord about 2 ft and 3 ft away, then look at the hum layer."},
            {"cause", "Test each output for a cause", "Turn on one output at a time on Make, and use Test a change on Watch."},
            {"battery", "Battery over 30 minutes", "Map for 30 minutes. Note the battery percent before and after, and whether the phone gets hot."}};

    private Checks() { }

    private static SharedPreferences kept(Context context) { return context.getSharedPreferences(KEPT, Context.MODE_PRIVATE); }

    static int left(Context context) {
        SharedPreferences p = kept(context);
        int n = 0;
        for (String[] c : ALL) if (!p.contains(c[0])) n++;
        return n;
    }

    /** One line a test, for the zip. */
    public static String report(Context context) {
        SharedPreferences p = kept(context);
        StringBuilder b = new StringBuilder();
        for (String[] c : ALL) b.append(c[0]).append('\t').append(p.getString(c[0], "not done")).append('\t').append(c[1]).append('\n');
        return b.toString();
    }

    /** changed runs after each tick. */
    static void show(Context context, Runnable changed) {
        SharedPreferences p = kept(context);
        String[] rows = new String[ALL.length];
        for (int i = 0; i < ALL.length; i++) {
            String got = p.getString(ALL[i][0], "");
            rows[i] = (got.startsWith("worked") ? "✓  " : got.startsWith("failed") ? "✗  " : "○  ") + ALL[i][1];
        }
        new AlertDialog.Builder(context).setTitle(R.string.s_tests).setItems(rows, (d, i) -> one(context, i, changed))
                .setNegativeButton(R.string.s_close, null).show();
    }

    private static void one(Context context, int i, Runnable changed) {
        new AlertDialog.Builder(context).setTitle(ALL[i][1]).setMessage(ALL[i][2])
                .setPositiveButton(R.string.s_worked, (d, w) -> mark(context, i, "worked", changed))
                .setNegativeButton(R.string.s_didn_t_work, (d, w) -> mark(context, i, "failed", changed))
                .setNeutralButton(R.string.s_not_done, (d, w) -> mark(context, i, null, changed))
                .show();
    }

    private static void mark(Context context, int i, String how, Runnable changed) {
        SharedPreferences.Editor edit = kept(context).edit();
        if (how == null) edit.remove(ALL[i][0]);
        else edit.putString(ALL[i][0], how + " " + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(new Date()));
        edit.apply();
        changed.run();
        show(context, changed);
    }
}
