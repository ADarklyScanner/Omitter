package site.referralmarket.fieldplay;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;
import android.service.quicksettings.TileService;

/** Quick Settings button that opens the app and runs a full scan. */
public class ScanTile extends TileService {
    static final String SCAN = "site.referralmarket.fieldplay.SCAN";

    @Override public void onClick() {
        Intent open = new Intent(this, MainActivity.class).setAction(SCAN)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE));
        } else {
            startActivityAndCollapse(open);
        }
    }
}
