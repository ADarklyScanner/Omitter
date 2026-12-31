package site.referralmarket.liminalmap;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Midnight purple and black. */
final class Look {
    static final int NIGHT = 0xFF0B0714, CARD = 0xFF221538, PURPLE = 0xFF5B2FA0, PALE = 0xFFE9E1F7, DIM = 0xFFA99BC4;
    /** Everything together, then one of its own for each sense, so a glance says which is showing. */
    static final int[] MIXED = {0xFF3B2A9E, 0xFF8A2FB5, 0xFFDB4C86, 0xFFF99A4E, 0xFFFBE58A}, MAGNET = {0xFF16245E, 0xFF1F55B0, 0xFF2AA3DD, 0xFF9BF1FF},
            CURRENT = {0xFF3D1D12, 0xFF8A3B12, 0xFFE07A1F, 0xFFFFD08A}, SOUND = {0xFF371447, 0xFF7D2487, 0xFFD9509F, 0xFFFFC2DC}, RADIO = {0xFF0F3A36, 0xFF17775A, 0xFF57BF4C, 0xFFE5F77C},
            GLOW = {0xFF2A2140, 0xFF6B5030, 0xFFC9982A, 0xFFFFF1B0};

    private Look() { }

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    /** 0 to 1, dark to bright. */
    static int ramp(int[] ramp, float f) {
        float at = Math.max(0, Math.min(0.9999f, Float.isNaN(f) ? 0 : f)) * (ramp.length - 1);
        return mix(ramp[(int) at], ramp[(int) at + 1], at - (int) at);
    }

    static int mix(int a, int b, float t) {
        int out = 0xFF;
        for (int shift = 16; shift >= 0; shift -= 8) out = out << 8 | Math.round((a >> shift & 255) + ((b >> shift & 255) - (a >> shift & 255)) * t);
        return out;
    }

    /** A small button for picking one of several. */
    static Button chip(Context c, String label) {
        Button b = button(c, label, false);
        b.setTextSize(13);
        b.setMinHeight(dp(c, 40));
        b.setMinimumHeight(dp(c, 40));
        b.setPadding(dp(c, 14), 0, dp(c, 14), 0);
        pick(b, false);
        return b;
    }

    static void pick(Button b, boolean on) {
        b.setSelected(on); // a screen reader says which one is chosen
        if (b.isSelected() == on && b.getTag() != null) return;
        b.setTag("");
        b.setSelected(on);
        b.setTextColor(on ? NIGHT : PALE);
        GradientDrawable box = new GradientDrawable();
        box.setColor(on ? 0xFFCDBBF7 : 0xD9221538);
        box.setCornerRadius(dp(b.getContext(), 20));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55E9E1F7), box, null));
    }

    static Button button(Context c, String label, boolean main) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(PALE);
        b.setStateListAnimator(null);
        b.setMinHeight(dp(c, 52));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMaxLines(1);
        b.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.setPadding(dp(c, 10), dp(c, 8), dp(c, 10), dp(c, 8));
        GradientDrawable box = new GradientDrawable();
        box.setColor(main ? PURPLE : CARD);
        box.setCornerRadius(dp(c, 10));
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x55E9E1F7), box, null));
        return b;
    }

    static TextView text(Context c, String value, float size, int color) {
        TextView t = new TextView(c);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    static LinearLayout.LayoutParams cell(Context c, float weight) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, weight);
        p.setMargins(dp(c, 4), dp(c, 4), dp(c, 4), dp(c, 4));
        return p;
    }
}
