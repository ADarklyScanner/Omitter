package site.referralmarket.liminalmap;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.AudioRecord;

/**
 * Keeps the app's own sound from getting in the way of what else the phone is playing.
 * Music, a car's Bluetooth, or earbuds are somebody else's sound: this app does not take
 * audio focus from them, does not change their volume, and does not borrow their microphone.
 */
public final class Shared {
    private Shared() { }

    /** True while music is playing, or the sound is going to Bluetooth (car, earbuds) or a wired headset. */
    public static boolean busy(Context context) {
        AudioManager audio = context.getSystemService(AudioManager.class);
        if (audio == null) return false;
        if (audio.isMusicActive()) return true;
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            switch (d.getType()) {
                case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP:
                case AudioDeviceInfo.TYPE_BLUETOOTH_SCO:
                case AudioDeviceInfo.TYPE_WIRED_HEADPHONES:
                case AudioDeviceInfo.TYPE_WIRED_HEADSET:
                case AudioDeviceInfo.TYPE_USB_HEADSET:
                case 26: // TYPE_BLE_HEADSET, which older compile targets do not name
                    return true;
                default:
            }
        }
        return false;
    }

    /**
     * Records from the phone's own microphone, never a car's or headset's. Recording from those
     * switches Bluetooth into its phone-call mode, which is what makes music tinny or drops the car link.
     */
    public static void ownMic(Context context, AudioRecord record) {
        AudioManager audio = context.getSystemService(AudioManager.class);
        if (audio == null || record == null) return;
        for (AudioDeviceInfo d : audio.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
            if (d.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC) {
                record.setPreferredDevice(d);
                return;
            }
        }
    }
}
