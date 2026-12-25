package site.referralmarket.liminalmap;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.wifi.aware.AttachCallback;
import android.net.wifi.aware.DiscoverySession;
import android.net.wifi.aware.DiscoverySessionCallback;
import android.net.wifi.aware.PeerHandle;
import android.net.wifi.aware.PublishConfig;
import android.net.wifi.aware.PublishDiscoverySession;
import android.net.wifi.aware.SubscribeConfig;
import android.net.wifi.aware.SubscribeDiscoverySession;
import android.net.wifi.aware.WifiAwareManager;
import android.net.wifi.aware.WifiAwareSession;
import android.net.wifi.rtt.RangingRequest;
import android.net.wifi.rtt.RangingResult;
import android.net.wifi.rtt.RangingResultCallback;
import android.net.wifi.rtt.WifiRttManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.List;

/**
 * Distance between the two phones by Wi-Fi: the one that stays announces itself over Wi-Fi Aware, straight to the
 * other phone with no router and no internet, and the walking one times messages there and back. Rough, but it
 * goes through walls, which chirps can't. It is only an extra: without it everything else carries on.
 * Everything here happens on the screen's thread.
 */
@SuppressLint({"MissingPermission", "NewApi"}) // both checked before anything is used
final class WifiRange {
    interface Listener { void wifi(double metres); }

    private static final String NAME = "omitter-pair";
    private static final long EVERY = 1000, AGAIN = 5000;

    private final Context context;
    private final boolean stays;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WifiAwareSession session;
    private DiscoverySession discovery;
    private PeerHandle peer;
    private boolean open, asking, attaching;
    private int misses;

    /** Why there is nothing, for the end of the map file. */
    volatile String about = "not started";
    private int asked, answered;

    WifiRange(Context context, boolean stays, Listener listener) {
        this.context = context.getApplicationContext();
        this.stays = stays;
        this.listener = listener;
    }

    static boolean able(Context c) {
        PackageManager p = c.getPackageManager();
        return Build.VERSION.SDK_INT >= 28 && p.hasSystemFeature(PackageManager.FEATURE_WIFI_AWARE) && p.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT);
    }

    /** What it asks for, none of which the link itself needs. */
    static String[] wanted() {
        if (Build.VERSION.SDK_INT < 28) return new String[0];
        return Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.NEARBY_WIFI_DEVICES, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}
                : new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION};
    }

    void start() {
        if (!able(context)) { about = "this phone can't"; return; }
        if (Build.VERSION.SDK_INT >= 33 && !Phone.granted(context, Manifest.permission.NEARBY_WIFI_DEVICES)
                || !Phone.granted(context, Manifest.permission.ACCESS_FINE_LOCATION)) { about = "not allowed"; return; }
        open = true;
        attach.run();
    }

    String about() { return about + ", answered " + answered + " of " + asked; }

    void close() {
        open = false;
        handler.removeCallbacksAndMessages(null);
        drop();
    }

    private void drop() {
        try {
            if (discovery != null) discovery.close();
            if (session != null) session.close();
        } catch (RuntimeException ignored) { } // Wi-Fi went off under us
        discovery = null;
        session = null;
        peer = null;
        asking = false;
        attaching = false;
        misses = 0;
    }

    /** Wi-Fi can be switched off, or taken by something else, at any time, so it starts over until it holds. */
    private void retry(String why) {
        if (!open) return;
        about = why;
        drop();
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(this.attach, AGAIN);
    }

    private final Runnable attach = new Runnable() {
        @Override public void run() {
            if (!open || session != null || attaching) return;
            WifiAwareManager aware = context.getSystemService(WifiAwareManager.class);
            if (aware == null || !aware.isAvailable()) { retry("Wi-Fi is off or busy"); return; }
            attaching = true;
            try {
                aware.attach(new AttachCallback() {
                    @Override public void onAttached(WifiAwareSession s) {
                        attaching = false;
                        if (!open) { s.close(); return; }
                        session = s;
                        meet();
                    }
                    @Override public void onAttachFailed() { retry("Wi-Fi wouldn't start it"); }
                }, handler);
            } catch (RuntimeException e) {
                retry("Wi-Fi wouldn't start it");
            }
        }
    };

    private void meet() {
        try {
            if (stays) {
                session.publish(new PublishConfig.Builder().setServiceName(NAME).setRangingEnabled(true).build(), new DiscoverySessionCallback() {
                    @Override public void onPublishStarted(PublishDiscoverySession s) { discovery = s; about = "waiting to be measured"; }
                    @Override public void onSessionConfigFailed() { retry("couldn't announce itself"); }
                    @Override public void onSessionTerminated() { retry("stopped by Android"); }
                }, handler);
            } else {
                session.subscribe(new SubscribeConfig.Builder().setServiceName(NAME).build(), new DiscoverySessionCallback() {
                    @Override public void onSubscribeStarted(SubscribeDiscoverySession s) { discovery = s; about = "looking"; }
                    @Override public void onServiceDiscovered(PeerHandle found, byte[] info, List<byte[]> filter) {
                        peer = found;
                        misses = 0;
                        about = "found it";
                        handler.removeCallbacks(measure);
                        handler.post(measure);
                    }
                    @Override public void onSessionConfigFailed() { retry("couldn't look"); }
                    @Override public void onSessionTerminated() { retry("stopped by Android"); }
                }, handler);
            }
        } catch (RuntimeException e) {
            retry("Wi-Fi wouldn't start it");
        }
    }

    private final Runnable measure = new Runnable() {
        @Override public void run() {
            if (!open || peer == null) return;
            handler.postDelayed(this, EVERY);
            WifiRttManager rtt = context.getSystemService(WifiRttManager.class);
            if (asking || rtt == null || !rtt.isAvailable()) return;
            try {
                asking = true;
                asked++;
                rtt.startRanging(new RangingRequest.Builder().addWifiAwarePeer(peer).build(), context.getMainExecutor(), heard());
            } catch (RuntimeException e) {
                asking = false;
                about = "couldn't ask";
            }
        }
    };

    // made when first needed: the class it is built on doesn't exist before Android 9
    private RangingResultCallback heard() {
        return new RangingResultCallback() {
            @Override public void onRangingFailure(int code) {
                asking = false;
                missed("ranging failed " + code);
            }

            @Override public void onRangingResults(List<RangingResult> results) {
                asking = false;
                if (!open) return;
                for (RangingResult r : results) {
                    if (r.getStatus() != RangingResult.STATUS_SUCCESS) { missed("no answer"); continue; }
                    misses = 0;
                    answered++;
                    about = "measuring";
                    listener.wifi(r.getDistanceMm() / 1000.0);
                }
            }
        };
    }

    private void missed(String why) {
        about = why;
        if (++misses >= 30) retry(why); // half a minute of nothing: look for it afresh
    }
}
