package site.referralmarket.fieldplay;

import android.content.Context;
import android.content.pm.FeatureInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.hardware.Sensor;
import android.hardware.SensorManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Vibrator;

import java.util.Arrays;
import java.util.Locale;
import java.util.Map;

/** What this particular phone says it can do. No names or addresses of anything nearby. */
final class PhoneReport {
    static String build(Context c) {
        StringBuilder b = new StringBuilder("Phone report\n");
        b.append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(", Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");

        b.append("\nSensors (name | type | range | resolution | fastest µs)\n");
        for (Sensor s : c.getSystemService(SensorManager.class).getSensorList(Sensor.TYPE_ALL)) {
            b.append(String.format(Locale.US, "%s | %s | %.2f | %.5f | %d\n", s.getName(), s.getStringType(),
                    s.getMaximumRange(), s.getResolution(), s.getMinDelay()));
        }

        AudioManager audio = c.getSystemService(AudioManager.class);
        b.append("\nAudio (in/out | type | sample rates)\n");
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_ALL)) {
            b.append(d.isSink() ? "out" : "in").append(" | ").append(d.getType())
                    .append(" | ").append(Arrays.toString(d.getSampleRates())).append('\n');
        }

        Vibrator v = Compat.vibrator(c);
        b.append("\nVibration strength control: ").append(v.hasAmplitudeControl()).append('\n');
        if (Build.VERSION.SDK_INT >= 34) b.append("Resonant frequency: ").append(v.getResonantFrequency()).append(" Hz\n");

        b.append("\nCameras\n");
        try {
            CameraManager cameras = c.getSystemService(CameraManager.class);
            for (String id : cameras.getCameraIdList()) {
                CameraCharacteristics info = cameras.getCameraCharacteristics(id);
                b.append(id).append(": flash ").append(info.get(CameraCharacteristics.FLASH_INFO_AVAILABLE));
                if (Build.VERSION.SDK_INT >= 33) {
                    b.append(", brightness levels ").append(info.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL));
                }
                b.append(", color filter ")
                        .append(info.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT)).append('\n');
            }
        } catch (Exception e) {
            b.append("unreadable: ").append(e.getMessage()).append('\n');
        }

        WifiManager wifi = c.getApplicationContext().getSystemService(WifiManager.class);
        b.append("\nWi-Fi 5 GHz: ").append(wifi.is5GHzBandSupported());
        if (Build.VERSION.SDK_INT >= 31) b.append(", 6 GHz: ").append(wifi.is6GHzBandSupported());
        if (Build.VERSION.SDK_INT >= 30) b.append(", scan throttling: ").append(wifi.isScanThrottleEnabled());

        b.append("\n\nPlugged into USB\n");
        for (UsbDevice d : c.getSystemService(UsbManager.class).getDeviceList().values()) {
            b.append(String.format(Locale.US, "%04x:%04x %s\n", d.getVendorId(), d.getProductId(), d.getProductName()));
        }

        b.append("\nFeatures\n");
        for (FeatureInfo f : c.getPackageManager().getSystemAvailableFeatures()) {
            if (f.name != null) b.append(f.name.replace("android.hardware.", "hw.")).append('\n');
        }

        Map<String, ?> own = c.getSharedPreferences("self", Context.MODE_PRIVATE).getAll();
        if (!own.isEmpty()) {
            b.append("\nReadings its own outputs move (reading: outputs, as bits)\n");
            for (Map.Entry<String, ?> e : own.entrySet()) b.append(e.getKey()).append(": ").append(e.getValue()).append('\n');
        }

        String caught = Turns.catches(c);
        if (!caught.isEmpty()) b.append("\nHotspot catches, taking turns\n").append(caught).append('\n');

        b.append("\nPermissions\n");
        try {
            PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), PackageManager.GET_PERMISSIONS);
            for (String name : p.requestedPermissions) {
                b.append(name.replace("android.permission.", "")).append(": ")
                        .append(Compat.granted(c, name) ? "yes" : "no").append('\n');
            }
        } catch (PackageManager.NameNotFoundException e) {
            b.append("unreadable\n");
        }
        return b.toString();
    }
}
