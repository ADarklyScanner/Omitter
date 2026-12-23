package site.referralmarket.fieldplay;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Size;

import java.nio.ByteBuffer;
import java.util.Collections;

/** Watches the back camera for movement or a light coming on. Pictures are never saved. */
final class CameraEye {
    /** dark: nothing but black for a few seconds, said once each time it is switched on. */
    interface Listener { void seen(float change, Bitmap preview); void failed(String why); void dark(); }

    private static final int ACROSS = 12, DOWN = 9;
    private final Context context;
    private final Listener listener;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private CameraDevice camera;
    private ImageReader reader;
    private int[] before;
    private int turn;
    private long lastFrame;
    private boolean on;

    CameraEye(Context context, Listener listener) { this.context = context; this.listener = listener; }

    boolean running() { return on; }

    /** The caller has already got camera permission. */
    @SuppressLint("MissingPermission")
    void start() {
        if (on) return;
        on = true;
        before = null;
        darkFrames = 0;
        try {
            CameraManager manager = context.getSystemService(CameraManager.class);
            for (String id : manager.getCameraIdList()) {
                CameraCharacteristics info = manager.getCameraCharacteristics(id);
                Integer facing = info.get(CameraCharacteristics.LENS_FACING);
                if (facing == null || facing != CameraCharacteristics.LENS_FACING_BACK) continue;
                StreamConfigurationMap map = info.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                if (map == null) continue;
                Size best = null;
                for (Size s : map.getOutputSizes(ImageFormat.YUV_420_888)) {
                    if (s.getWidth() >= 320 && (best == null || s.getWidth() * s.getHeight() < best.getWidth() * best.getHeight())) best = s;
                }
                if (best == null) continue;
                Integer o = info.get(CameraCharacteristics.SENSOR_ORIENTATION);
                turn = o == null ? 90 : o;
                reader = ImageReader.newInstance(best.getWidth(), best.getHeight(), ImageFormat.YUV_420_888, 2);
                reader.setOnImageAvailableListener(this::frame, handler);
                manager.openCamera(id, opened, handler);
                return;
            }
            fail("No usable camera");
        } catch (Exception e) {
            fail("Camera: " + e.getMessage());
        }
    }

    private final CameraDevice.StateCallback opened = new CameraDevice.StateCallback() {
        @SuppressWarnings("deprecation")
        @Override public void onOpened(CameraDevice device) {
            if (!on) { device.close(); return; }
            camera = device;
            try {
                CaptureRequest.Builder request = device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                request.addTarget(reader.getSurface());
                device.createCaptureSession(Collections.singletonList(reader.getSurface()),
                        new CameraCaptureSession.StateCallback() {
                            @Override public void onConfigured(CameraCaptureSession session) {
                                if (!on) return;
                                try {
                                    session.setRepeatingRequest(request.build(), null, handler);
                                } catch (Exception e) {
                                    fail("Camera: " + e.getMessage());
                                }
                            }
                            @Override public void onConfigureFailed(CameraCaptureSession session) { fail("Camera could not start"); }
                        }, handler);
            } catch (Exception e) {
                fail("Camera: " + e.getMessage());
            }
        }
        @Override public void onDisconnected(CameraDevice device) { device.close(); fail("Another app took the camera"); }
        @Override public void onError(CameraDevice device, int error) { device.close(); fail("Camera error " + error); }
    };

    private void frame(ImageReader from) {
        try (Image image = from.acquireLatestImage()) {
            long now = SystemClock.elapsedRealtime();
            if (image == null || !on || now - lastFrame < 200) return;
            lastFrame = now;
            Image.Plane plane = image.getPlanes()[0]; // brightness only
            ByteBuffer pixels = plane.getBuffer();
            int stride = plane.getRowStride(), w = image.getWidth(), h = image.getHeight();
            int step = Math.max(1, w / 160), sw = w / step, sh = h / step;
            int[] small = new int[sw * sh];
            long[] sum = new long[ACROSS * DOWN];
            int[] count = new int[ACROSS * DOWN];
            for (int y = 0; y < sh; y++) {
                for (int x = 0; x < sw; x++) {
                    int v = pixels.get(y * step * stride + x * step * plane.getPixelStride()) & 255;
                    small[y * sw + x] = 0xFF000000 | v << 16 | v << 8 | v;
                    int cell = y * DOWN / sh * ACROSS + x * ACROSS / sw;
                    sum[cell] += v;
                    count[cell]++;
                }
            }
            long all = 0;
            for (long s : sum) all += s;
            darkFrames = all / Math.max(1, sw * sh) < 22 ? darkFrames + 1 : 0;
            if (darkFrames == 12) listener.dark(); // frames are taken five a second
            int[] cells = new int[ACROSS * DOWN];
            int most = 0;
            for (int i = 0; i < cells.length; i++) {
                cells[i] = (int) (sum[i] / Math.max(1, count[i]));
                if (before != null) most = Math.max(most, Math.abs(cells[i] - before[i]));
            }
            before = cells;
            Matrix upright = new Matrix();
            upright.postRotate(turn);
            listener.seen(most, Bitmap.createBitmap(Bitmap.createBitmap(small, sw, sh, Bitmap.Config.ARGB_8888),
                    0, 0, sw, sh, upright, false));
        }
    }

    private int darkFrames;

    private void fail(String why) {
        if (!on) return;
        stop();
        listener.failed(why);
    }

    void stop() {
        on = false;
        if (camera != null) { camera.close(); camera = null; }
        if (reader != null) { reader.close(); reader = null; }
    }
}
