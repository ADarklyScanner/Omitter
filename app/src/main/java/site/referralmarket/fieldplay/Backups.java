package site.referralmarket.fieldplay;

import android.app.Activity;
import android.app.AlertDialog;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Runs a back up or a restore with a box up while it works, and says how it went. */
final class Backups {
    private Backups() { }

    static void write(Activity activity, Uri file, String version) {
        AlertDialog busy = new AlertDialog.Builder(activity).setMessage(R.string.s_backing_up).setCancelable(false).show();
        Handler handler = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String said;
            try (OutputStream out = activity.getContentResolver().openOutputStream(file)) {
                Backup.write(activity, out, version);
                said = "Backed up";
            } catch (IOException | RuntimeException e) {
                said = "Back up failed: " + Why.of(e);
            }
            String last = said;
            handler.post(() -> finish(activity, busy, last));
        }).start();
    }

    /** The screen is rebuilt after a restore that worked; failed is run after one that didn't. */
    static void read(Activity activity, Uri file, Runnable failed) {
        AlertDialog busy = new AlertDialog.Builder(activity).setMessage(R.string.s_restoring).setCancelable(false).show();
        Handler handler = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            String wrong = null;
            try (InputStream in = activity.getContentResolver().openInputStream(file)) {
                Backup.read(activity, in);
            } catch (IOException | RuntimeException e) {
                wrong = Why.of(e);
            }
            String why = wrong;
            handler.post(() -> {
                finish(activity, busy, why == null ? "Restored" : "Restore failed: " + why);
                if (why == null) activity.recreate();
                else failed.run();
            });
        }).start();
    }

    private static void finish(Activity activity, AlertDialog busy, String said) {
        if (!activity.isDestroyed()) busy.dismiss();
        Toast.makeText(activity, said, Toast.LENGTH_SHORT).show();
    }
}
