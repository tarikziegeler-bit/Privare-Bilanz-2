package de.autoklang.app;

import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;

/** Worueber das Handy gerade Musik abspielt. */
final class Output {
    static final AudioAttributes ATTRIBUTES = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build();

    private Output() {}

    static AudioDeviceInfo current(AudioManager m) {
        if (Build.VERSION.SDK_INT >= 33) {
            for (AudioDeviceInfo d : m.getAudioDevicesForAttributes(ATTRIBUTES)) return d;
        }
        int[] order = {AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_USB_ACCESSORY, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
                AudioDeviceInfo.TYPE_AUX_LINE, AudioDeviceInfo.TYPE_LINE_ANALOG};
        AudioDeviceInfo[] all = m.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
        for (int type : order) for (AudioDeviceInfo d : all) if (d.getType() == type) return d;
        return null;
    }

    static boolean isPhone(AudioDeviceInfo d) {
        return d == null || d.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                || d.getType() == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                || Build.VERSION.SDK_INT >= 30 && d.getType() == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE;
    }
}
