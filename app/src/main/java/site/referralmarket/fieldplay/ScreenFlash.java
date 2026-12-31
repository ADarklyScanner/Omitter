package site.referralmarket.fieldplay;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.view.View;
import android.view.WindowManager;

/** The whole screen as an output, flashing a color. */
final class ScreenFlash {
    private final Activity activity;
    private final Runnable tapped, cancelled;
    private Dialog flash;
    private View flashView;

    ScreenFlash(Activity activity, Runnable tapped, Runnable cancelled) {
        this.activity = activity;
        this.tapped = tapped;
        this.cancelled = cancelled;
    }

    /** A strength below nought takes the flash away. */
    void show(boolean on, int color, int strength) {
        if (strength < 0) {
            if (flash != null) { flash.dismiss(); flash = null; }
            return;
        }
        if (flash == null) {
            flash = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
            flashView = new View(activity);
            flashView.setContentDescription("Screen flash. Tap to stop");
            flashView.setOnClickListener(v -> tapped.run());
            flash.setContentView(flashView);
            flash.setOnCancelListener(d -> cancelled.run());
            flash.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            flash.show();
        }
        int[] colors = {Color.WHITE, Color.RED, Color.GREEN, Color.BLUE};
        flashView.setBackgroundColor(on ? colors[color] : Color.BLACK);
        WindowManager.LayoutParams p = flash.getWindow().getAttributes();
        float brightness = Math.max(0.05f, strength / 100f);
        if (p.screenBrightness != brightness) {
            p.screenBrightness = brightness;
            flash.getWindow().setAttributes(p);
        }
    }
}
