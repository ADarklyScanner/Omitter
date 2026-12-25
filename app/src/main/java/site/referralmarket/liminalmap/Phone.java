package site.referralmarket.liminalmap;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;

/** The places where older phones do things differently. */
final class Phone {
    private Phone() { }

    static boolean granted(Context c, String permission) {
        if ((permission.equals(Manifest.permission.BLUETOOTH_SCAN) || permission.equals(Manifest.permission.BLUETOOTH_CONNECT))
                && Build.VERSION.SDK_INT < 31) return true;
        if (permission.equals(Manifest.permission.POST_NOTIFICATIONS) && Build.VERSION.SDK_INT < 33) return true;
        return c.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    static List<String> missing(Context c, String... permissions) {
        List<String> list = new ArrayList<>();
        for (String p : permissions) if (!granted(c, p)) list.add(p);
        return list;
    }
}
