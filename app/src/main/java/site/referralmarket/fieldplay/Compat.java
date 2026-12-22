package site.referralmarket.fieldplay;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Vibrator;
import android.os.VibratorManager;

import java.util.ArrayList;
import java.util.List;

/** The places where older phones do things differently. */
final class Compat {
    private Compat() { }

    /** Some permissions did not exist yet on older Android, so there is nothing to ask for. */
    private static boolean exists(String permission) {
        switch (permission) {
            case Manifest.permission.BLUETOOTH_SCAN:
            case Manifest.permission.BLUETOOTH_CONNECT:
            case Manifest.permission.BLUETOOTH_ADVERTISE:
                return Build.VERSION.SDK_INT >= 31;
            case Manifest.permission.NEARBY_WIFI_DEVICES:
            case Manifest.permission.POST_NOTIFICATIONS:
                return Build.VERSION.SDK_INT >= 33;
            default:
                return true;
        }
    }

    static boolean granted(Context context, String permission) {
        return !exists(permission) || context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    static List<String> missing(Context context, String... permissions) {
        List<String> missing = new ArrayList<>();
        for (String p : permissions) if (!granted(context, p)) missing.add(p);
        return missing;
    }

    @SuppressWarnings("deprecation")
    static Vibrator vibrator(Context context) {
        return Build.VERSION.SDK_INT >= 31
                ? context.getSystemService(VibratorManager.class).getDefaultVibrator()
                : context.getSystemService(Vibrator.class);
    }
}
