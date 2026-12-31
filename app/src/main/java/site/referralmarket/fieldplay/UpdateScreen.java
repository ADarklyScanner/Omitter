package site.referralmarket.fieldplay;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Looks for a newer Omitter, on opening and when asked, and hands it to Android to install over this one. */
public final class UpdateScreen {
    private static final String APK = "Omitter.apk";
    private static final long AGAIN_MS = 60 * 60 * 1000; // coming back within the hour doesn't ask GitHub twice
    private static boolean busy;
    private static long looked = -AGAIN_MS;

    private UpdateScreen() { }

    static void check(Activity activity) {
        if (busy) return;
        say(activity, "Checking");
        look(activity, true);
    }

    /** On opening: says nothing at all unless there is a newer one ready to install. */
    public static void checkQuietly(Activity activity) {
        if (busy || SystemClock.elapsedRealtime() - looked < AGAIN_MS) return;
        look(activity, false);
    }

    private static void look(Activity activity, boolean asked) {
        busy = true;
        looked = SystemClock.elapsedRealtime();
        Handler handler = new Handler(Looper.getMainLooper());
        new Thread(() -> {
            Updates.Release found = null;
            String wrong = null;
            try {
                HttpURLConnection to = open(Updates.LATEST);
                try (InputStream in = to.getInputStream()) {
                    ByteArrayOutputStream all = new ByteArrayOutputStream();
                    copy(in, all, 2_000_000);
                    found = Updates.parse(all.toString("UTF-8"));
                } finally {
                    to.disconnect();
                }
            } catch (IOException | RuntimeException e) { wrong = Why.of(e); }
            Updates.Release release = found;
            String why = wrong;
            handler.post(() -> {
                busy = false;
                if (!activity.isDestroyed() && !activity.isFinishing()) answer(activity, release, asked, why);
            });
        }).start();
    }

    private static void answer(Activity activity, Updates.Release release, boolean asked, String why) {
        if (!asked && (release == null || release.apk.isEmpty() || !Updates.newer(release, build(activity)))) return;
        AlertDialog.Builder b = new AlertDialog.Builder(activity).setTitle(R.string.s_updates);
        if (release == null) {
            b.setMessage("Couldn't check for updates: " + (why == null ? "GitHub gave no release" : why) + ".").setPositiveButton(R.string.s_ok, null).show();
            return;
        }
        String mine = "";
        try {
            mine = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) { }
        if (!Updates.newer(release, build(activity))) {
            b.setMessage("You have the newest, " + mine + ".").setPositiveButton(R.string.s_ok, null).show();
        } else if (release.apk.isEmpty()) {
            b.setMessage(release.tag + " is out, but its download is still being made. Try again in a few minutes.")
                    .setPositiveButton(R.string.s_ok, null).show();
        } else {
            b.setTitle(release.tag + " is out").setMessage(release.notes)
                    .setPositiveButton(R.string.s_update, (d, w) -> fetch(activity, release))
                    .setNegativeButton(R.string.s_not_now, null).show();
        }
    }

    private static long build(Activity activity) {
        try {
            PackageInfo info = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
        } catch (PackageManager.NameNotFoundException e) {
            return Long.MAX_VALUE; // can't tell, so offer nothing
        }
    }

    private static void fetch(Activity activity, Updates.Release release) {
        if (busy) return;
        busy = true;
        AlertDialog waiting = new AlertDialog.Builder(activity).setMessage(R.string.s_downloading).setCancelable(false).show();
        Handler handler = new Handler(Looper.getMainLooper());
        File file = ShareFile.place(activity, APK);
        new Thread(() -> {
            boolean whole = false;
            String wrong = "it stopped part way";
            try {
                HttpURLConnection from = open(release.apk);
                try (InputStream in = from.getInputStream(); OutputStream out = new FileOutputStream(file)) {
                    long expected = from.getContentLength();
                    long got = copy(in, out, 200_000_000);
                    whole = expected < 0 || got == expected;
                } finally {
                    from.disconnect();
                }
            } catch (IOException | RuntimeException e) { wrong = Why.of(e); }
            boolean done = whole;
            String why = wrong;
            handler.post(() -> {
                busy = false;
                if (activity.isDestroyed()) return;
                waiting.dismiss();
                if (done) install(activity);
                else say(activity, "The download didn't finish: " + why);
            });
        }).start();
    }

    /** Android asks first, and refuses anything not signed with the same key as this copy. */
    private static void install(Activity activity) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(ShareFile.address(activity, APK), "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (ActivityNotFoundException e) {
            say(activity, "This phone has nothing that can install it");
        }
    }

    private static HttpURLConnection open(String address) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(address).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "Omitter");
        if (c.getResponseCode() != 200) {
            c.disconnect();
            throw new IOException("answered " + c.getResponseCode());
        }
        return c;
    }

    private static long copy(InputStream in, OutputStream out, long most) throws IOException {
        byte[] some = new byte[65536];
        long all = 0;
        for (int n; (n = in.read(some)) > 0; ) {
            if ((all += n) > most) throw new IOException("too big");
            out.write(some, 0, n);
        }
        return all;
    }

    private static void say(Activity activity, String words) { Toast.makeText(activity, words, Toast.LENGTH_SHORT).show(); }
}
