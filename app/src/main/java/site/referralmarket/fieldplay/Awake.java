package site.referralmarket.fieldplay;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

/**
 * Keeps the processor awake for as long as it is wanted. Each hold lasts an hour and is renewed well before that,
 * so it never runs out part way through a long watch, and still lets go by itself if the renewing stops.
 */
public final class Awake {
    private static final long HOLD_MS = 60 * 60 * 1000L, RENEW_MS = 30 * 60 * 1000L;
    private final PowerManager.WakeLock lock;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable renew = this::hold;

    public Awake(Context context, String tag) {
        lock = context.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, tag);
        lock.setReferenceCounted(false);
    }

    public void hold() {
        handler.removeCallbacks(renew);
        lock.acquire(HOLD_MS);
        handler.postDelayed(renew, RENEW_MS);
    }

    public void release() {
        handler.removeCallbacks(renew);
        if (lock.isHeld()) lock.release();
    }
}
