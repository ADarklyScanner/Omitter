package site.referralmarket.fieldplay;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

/** Holds the app awake while it watches with the screen off or behind other apps. */
public class KeepService extends Service {
    static final String STOP = "site.referralmarket.fieldplay.STOP";
    static boolean up;
    private PowerManager.WakeLock awake;

    private boolean has(String permission) { return Compat.granted(this, permission); }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager notes = getSystemService(NotificationManager.class);
        notes.createNotificationChannel(new NotificationChannel("keep", "Running", NotificationManager.IMPORTANCE_LOW));
        Intent open = new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        Notification note = new Notification.Builder(this, "keep")
                .setSmallIcon(R.drawable.tile)
                .setContentTitle("Omitter is running")
                .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
                .addAction(new Notification.Action.Builder(null, "Stop",
                        PendingIntent.getActivity(this, 1, new Intent(open).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)).build())
                .build();
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                int types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
                if (Build.VERSION.SDK_INT >= 30 && has(Manifest.permission.RECORD_AUDIO)) {
                    types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                }
                if (has(Manifest.permission.ACCESS_FINE_LOCATION)) types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
                startForeground(1, note, types);
            } else {
                startForeground(1, note);
            }
        } catch (RuntimeException e) {
            stopSelf();
            return START_NOT_STICKY;
        }
        up = true;
        if (awake == null) {
            awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "fieldplay:keep");
            awake.acquire(4 * 60 * 60 * 1000L); // never forever
        }
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        up = false;
        if (awake != null && awake.isHeld()) awake.release();
        awake = null;
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
