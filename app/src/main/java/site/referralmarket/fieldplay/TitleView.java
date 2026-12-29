package site.referralmarket.fieldplay;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.widget.TextView;

import java.util.Random;

/** The name at the top. Now and then the O slips into an E and gives off one ring. */
final class TitleView extends TextView {
    private static final long RING_MS = 900, E_MS = 180;
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random random = new Random();
    private float spread = -1; // 0 to 1 while a ring is going out
    private ValueAnimator going;

    private final Runnable blip = this::blip;
    private final Runnable back = () -> setText("Omitter");

    TitleView(Context c) {
        super(c);
        setText("Omitter");
        setContentDescription("Omitter"); // a screen reader hears one steady name
        ring.setStyle(Paint.Style.STROKE);
    }

    private void blip() {
        if (ValueAnimator.areAnimatorsEnabled()) { // not when the phone has animations turned off
            setText("Emitter");
            postDelayed(back, E_MS);
            going = ValueAnimator.ofFloat(0, 1).setDuration(RING_MS);
            going.addUpdateListener(a -> {
                float at = (float) a.getAnimatedValue();
                spread = at < 1 ? at : -1;
                invalidate();
            });
            going.start();
        }
        postDelayed(blip, 20000 + random.nextInt(25000)); // rare, so it reads as a signal and not a fault
    }

    @Override
    protected void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        removeCallbacks(blip);
        removeCallbacks(back);
        if (going != null) going.cancel();
        spread = -1;
        setText("Omitter");
        if (visible) postDelayed(blip, 3000); // once soon after opening
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (spread < 0) return;
        float dp = getResources().getDisplayMetrics().density;
        ring.setColor(getCurrentTextColor()); // whatever color the title is
        ring.setAlpha(Math.round(200 * (1 - spread)));
        ring.setStrokeWidth((2 - spread) * dp);
        canvas.drawCircle(getPaddingLeft() + getPaint().measureText("O") / 2, getHeight() / 2f, (7 + 17 * spread) * dp, ring);
    }
}
