package site.referralmarket.fieldplay;

import android.app.Activity;
import android.app.AlertDialog;

/** How to make the coil. */
final class CoilHowTo {
    private CoilHowTo() { }

    static void show(Activity activity) {
        new AlertDialog.Builder(activity)
                .setTitle(R.string.s_coil_how_to)
                .setMessage(R.string.s_parts_usb_c_to_3_5)
                .setPositiveButton(R.string.s_ok, null)
                .show();
    }
}
