package site.referralmarket.fieldplay;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.res.ColorStateList;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** Deep teal and gold. */
final class Look {
    static final int TEAL = 0xFF0B6E6E, CARD = 0xFF0F4747, GOLD = 0xFFD9B66F, CREAM = 0xFFF4ECD8;
    static final int GREEN = 0xFF3FD18B, AMBER = 0xFFF0B443, RED = 0xFFE5534B, GREY = 0xFF6F8583;

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static GradientDrawable box(Context c, int fill, int edge, float width) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(c, 8));
        if (width > 0) d.setStroke(dp(c, width), edge);
        return d;
    }

    static void press(Context c, android.view.View v, int fill, int edge, float width) {
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55D9B66F), box(c, fill, edge, width), null));
    }

    static Button button(Context c, String label) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(CREAM);
        b.setStateListAnimator(null);
        b.setMinHeight(dp(c, 48));
        b.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8));
        press(c, b, CARD, 0, 0);
        return b;
    }

    /** The one button on a screen that matters most. */
    static Button main(Context c, String label) {
        Button b = button(c, label);
        press(c, b, TEAL, 0, 0);
        return b;
    }

    static Switch toggle(Context c, String label, boolean on) {
        Switch s = new Switch(c);
        s.setText(label);
        s.setTextSize(15);
        s.setTextColor(CREAM);
        s.setChecked(on);
        s.setMinHeight(dp(c, 48));
        s.setPadding(dp(c, 14), dp(c, 4), dp(c, 10), dp(c, 4));
        press(c, s, CARD, 0, 0);
        return s;
    }

    static TextView text(Context c, String value, float size, int color) {
        TextView t = new TextView(c);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    static TextView heading(Context c, String value) {
        TextView t = text(c, value, 15, GOLD);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        if (android.os.Build.VERSION.SDK_INT >= 28) t.setAccessibilityHeading(true);
        t.setPadding(dp(c, 6), dp(c, 20), 0, dp(c, 6));
        return t;
    }

    static LinearLayout.LayoutParams cell(Context c, int width, float weight) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(width, -1, weight);
        p.setMargins(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4));
        return p;
    }
}
