package site.referralmarket.liminalmap;

import android.content.Context;
import android.media.Image;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.os.SystemClock;

import com.google.ar.core.Camera;
import com.google.ar.core.CameraIntrinsics;
import com.google.ar.core.Config;
import com.google.ar.core.Frame;
import com.google.ar.core.PointCloud;
import com.google.ar.core.Pose;
import com.google.ar.core.Session;
import com.google.ar.core.TrackingFailureReason;
import com.google.ar.core.TrackingState;
import com.google.ar.core.exceptions.CameraNotAvailableException;
import com.google.ar.core.exceptions.NotYetAvailableException;
import com.google.ar.core.exceptions.UnavailableException;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.util.Arrays;
import java.util.Random;

/**
 * Follows where the phone is by watching the room go by, and picks up the room's shape on the way. No picture is ever
 * kept or shown. Everything it reports has z up, in metres from where it started.
 */
final class Eye {
    interface Listener {
        /** aim is where the charging port end points. */
        void pose(long elapsedMs, float[] place, float[] aim);
        void points(long elapsedMs, float[] points);
        void state(boolean sees, String trouble);
    }

    private final Context context;
    private final Listener listener;
    private volatile boolean running, resting;
    private Thread thread;
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext gl = EGL14.EGL_NO_CONTEXT;
    private EGLSurface surface = EGL14.EGL_NO_SURFACE;
    private boolean depth;
    private final Random random = new Random();
    private long pointsAt, lastDepth, lookedAt, darkSince;
    volatile boolean blind; // nothing but black for a few seconds: a cover left on, or a dark room
    private int glow = 255; // how bright the last picture was
    private long dimSince, litAt;
    private boolean lit, pointless; // the flashlight is on; it was tried and showed nothing, so something is over it

    private void sight(Frame frame) {
        long now = SystemClock.elapsedRealtime();
        if (now - lookedAt < 500) return;
        lookedAt = now;
        try (Image image = frame.acquireCameraImage()) {
            Image.Plane light = image.getPlanes()[0]; // brightness only
            ByteBuffer b = light.getBuffer();
            long sum = 0;
            int n = 0;
            for (int i = 0; i < b.limit(); i += 997) { sum += b.get(i) & 255; n++; }
            if (n > 0) glow = (int) (sum / n);
            if (n == 0 || sum / n >= 22) darkSince = 0; else if (darkSince == 0) darkSince = now;
            blind = darkSince != 0 && now - darkSince > 2500;
        } catch (NotYetAvailableException e) { // the next one will do
        }
    }
    Eye(Context context, Listener listener) { this.context = context; this.listener = listener; }

    /** Turns the flashlight on in a room too dim to follow, and leaves it on for the walk. */
    private void light(Session session, Config config, boolean dark) {
        long now = SystemClock.elapsedRealtime();
        if (!context.getSharedPreferences("settings", Context.MODE_PRIVATE).getBoolean("torch", true)) return;
        if (!lit) {
            if (!dark && glow >= 40) { dimSince = 0; return; }
            if (dimSince == 0) dimSince = now;
            if (pointless || now - dimSince < 1200) return;
        } else if (glow >= 8 || now - litAt < 6000) return; // still black with it on: a cover
        try {
            config.setFlashMode(lit ? Config.FlashMode.OFF : Config.FlashMode.TORCH);
            session.configure(config);
            pointless = lit;
            lit = !lit;
            litAt = now;
        } catch (RuntimeException e) {
            pointless = true; // no flashlight to be had here
        }
    }

    void start() {
        running = true;
        thread = new Thread(this::run, "eye");
        thread.start();
    }

    /** Android takes the camera away when the app is not on screen, and a pocket is dark anyway. */
    void rest(boolean on) { resting = on; }

    void stop() {
        running = false;
        if (thread != null) try { thread.join(3000); } catch (InterruptedException ignored) { }
        thread = null;
    }

    private void run() {
        Session session = null;
        boolean awake = false;
        try {
            int texture = canvas();
            session = new Session(context);
            Config config = new Config(session);
            depth = session.isDepthModeSupported(Config.DepthMode.RAW_DEPTH_ONLY);
            config.setDepthMode(depth ? Config.DepthMode.RAW_DEPTH_ONLY : Config.DepthMode.DISABLED);
            config.setFocusMode(Config.FocusMode.AUTO);
            config.setLightEstimationMode(Config.LightEstimationMode.DISABLED);
            config.setPlaneFindingMode(Config.PlaneFindingMode.DISABLED);
            config.setUpdateMode(Config.UpdateMode.BLOCKING);
            session.configure(config);
            session.setCameraTextureName(texture);
            session.setDisplayGeometry(0, 1080, 1920);
            Boolean saw = null;
            String why = null;
            while (running) {
                if (resting) {
                    if (awake) { session.pause(); awake = false; }
                    blind = false;
                    darkSince = 0;
                    if (saw == null || saw) { saw = false; why = null; listener.state(false, ""); }
                    SystemClock.sleep(100);
                    continue;
                }
                if (!awake) { session.resume(); awake = true; }
                Frame frame = session.update();
                Camera camera = frame.getCamera();
                sight(frame);
                boolean sees = camera.getTrackingState() == TrackingState.TRACKING;
                light(session, config, !sees && camera.getTrackingFailureReason() == TrackingFailureReason.INSUFFICIENT_LIGHT);
                String trouble = sees ? "" : reason(camera);
                if (saw == null || sees != saw || !trouble.equals(why)) { saw = sees; why = trouble; listener.state(sees, trouble); }
                if (sees) look(frame, camera);
            }
        } catch (UnavailableException | CameraNotAvailableException | RuntimeException e) {
            listener.state(false, "The camera isn't available, so this walk goes by steps and echoes");
        } finally {
            if (session != null) {
                if (awake) session.pause();
                session.close();
            }
            uncanvas();
        }
    }

    private static String reason(Camera camera) {
        switch (camera.getTrackingFailureReason()) {
            case INSUFFICIENT_LIGHT: return "Too dark for the camera to follow";
            case EXCESSIVE_MOTION: return "Moving too fast for the camera to follow";
            case INSUFFICIENT_FEATURES: return "Too plain for the camera to follow. Point it at something with detail";
            case CAMERA_UNAVAILABLE: return "Another app is using the camera";
            default: return "Finding its place. Move the phone slowly";
        }
    }

    private static float[] zUp(float x, float y, float z) { return new float[]{x, -z, y}; }

    private void look(Frame frame, Camera camera) {
        long now = SystemClock.elapsedRealtime(), ms = frame.getTimestamp() / 1000000;
        if (Math.abs(ms - now) > 2000) ms = now - 60; // some cameras keep their own time
        Pose phone = frame.getAndroidSensorPose();
        float[] at = phone.getTranslation(), to = phone.rotateVector(new float[]{0, -1, 0});
        listener.pose(ms, zUp(at[0], at[1], at[2]), zUp(to[0], to[1], to[2]));
        if (now - pointsAt < 400) return;
        float[] points = depth ? fromDepth(frame, camera) : fromCorners(frame);
        if (points.length < 9) return;
        pointsAt = now;
        listener.points(ms, points);
    }

    /** The surest spots in the depth picture, enough for the shape of what stands on a shelf. */
    private float[] fromDepth(Frame frame, Camera camera) {
        try (Image far = frame.acquireRawDepthImage16Bits(); Image sure = frame.acquireRawDepthConfidenceImage()) {
            if (far.getTimestamp() == lastDepth) return new float[0];
            lastDepth = far.getTimestamp();
            int w = far.getWidth(), h = far.getHeight();
            Image.Plane a = far.getPlanes()[0], b = sure.getPlanes()[0];
            ShortBuffer metres = a.getBuffer().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            ByteBuffer trust = b.getBuffer();
            CameraIntrinsics lens = camera.getTextureIntrinsics();
            float[] f = lens.getFocalLength(), c = lens.getPrincipalPoint();
            int[] size = lens.getImageDimensions();
            float fx = f[0] * w / size[0], fy = f[1] * h / size[1], cx = c[0] * w / size[0], cy = c[1] * h / size[1];
            Pose pose = camera.getPose();
            float[] out = new float[300 * 3];
            int n = 0;
            for (int go = 0; go < 2000 && n < out.length; go++) {
                int x = random.nextInt(w), y = random.nextInt(h);
                int mm = metres.get(y * (a.getRowStride() / 2) + x * (a.getPixelStride() / 2)) & 0xffff;
                if (mm < 250 || mm > 6000 || (trust.get(y * b.getRowStride() + x * b.getPixelStride()) & 255) < 140) continue;
                float d = mm / 1000f;
                float[] p = pose.transformPoint(new float[]{(x - cx) * d / fx, (cy - y) * d / fy, -d});
                float[] up = zUp(p[0], p[1], p[2]);
                out[n++] = up[0]; out[n++] = up[1]; out[n++] = up[2];
            }
            return Arrays.copyOf(out, n);
        } catch (NotYetAvailableException e) {
            return new float[0];
        }
    }

    /** Phones without depth still notice corners and edges. */
    private float[] fromCorners(Frame frame) {
        try (PointCloud cloud = frame.acquirePointCloud()) {
            FloatBuffer b = cloud.getPoints();
            float[] out = new float[80 * 3];
            int n = 0;
            while (b.remaining() >= 4 && n < out.length) {
                float x = b.get(), y = b.get(), z = b.get(), trust = b.get();
                if (trust < 0.4f) continue;
                float[] up = zUp(x, y, z);
                out[n++] = up[0]; out[n++] = up[1]; out[n++] = up[2];
            }
            return Arrays.copyOf(out, n);
        }
    }

    /** ARCore wants somewhere to put the picture, even one nobody looks at. */
    private int canvas() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] version = new int[2], found = new int[1];
        EGL14.eglInitialize(display, version, 0, version, 1);
        EGLConfig[] configs = new EGLConfig[1];
        EGL14.eglChooseConfig(display, new int[]{EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_NONE}, 0, configs, 0, 1, found, 0);
        gl = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
        surface = EGL14.eglCreatePbufferSurface(display, configs[0], new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
        if (!EGL14.eglMakeCurrent(display, surface, surface, gl)) throw new IllegalStateException("no graphics");
        int[] texture = new int[1];
        GLES20.glGenTextures(1, texture, 0);
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture[0]);
        return texture[0];
    }

    private void uncanvas() {
        if (display == EGL14.EGL_NO_DISPLAY) return;
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
        if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
        if (gl != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, gl);
        EGL14.eglReleaseThread();
        display = EGL14.EGL_NO_DISPLAY;
    }
}
