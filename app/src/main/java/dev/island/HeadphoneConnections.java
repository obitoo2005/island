package dev.island;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;

import dev.island.ui.IslandItem;

/** Briefly presents a listening device that connects or disconnects while Island is active. */
public final class HeadphoneConnections {
    private final AudioManager audio;
    private final SharedPreferences preferences;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable expire = this::clear;
    private AudioDeviceCallback callback;
    private IslandItem current;
    private int deviceId;

    public HeadphoneConnections(Context context, SharedPreferences preferences, Runnable changed) {
        audio = context.getSystemService(AudioManager.class);
        this.preferences = preferences;
        this.changed = changed;
    }

    public IslandItem current() {
        return current;
    }

    public void setWatching(boolean active) {
        if (audio == null || active == (callback != null)) return;
        if (!active) {
            audio.unregisterAudioDeviceCallback(callback);
            callback = null;
            main.removeCallbacks(expire);
            current = null;
            return;
        }
        callback = new AudioDeviceCallback() {
            private boolean receivedInitialInventory;

            @Override public void onAudioDevicesAdded(AudioDeviceInfo[] devices) {
                if (callback != this) return;
                if (!receivedInitialInventory) {
                    receivedInitialInventory = true;
                    return;
                }
                for (AudioDeviceInfo device : devices) {
                    if (device.isSink() && isHeadphone(device.getType())) {
                        show(device, true);
                        return;
                    }
                }
            }

            @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] devices) {
                if (callback != this) return;
                for (AudioDeviceInfo device : devices) {
                    if (device.isSink() && isHeadphone(device.getType())) {
                        show(device, false);
                        return;
                    }
                }
            }
        };
        audio.registerAudioDeviceCallback(callback, main);
    }

    private static boolean isHeadphone(int type) {
        return type == AudioDeviceInfo.TYPE_WIRED_HEADSET || type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                || type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_BLE_HEADSET
                || type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_HEARING_AID;
    }

    private void show(AudioDeviceInfo device, boolean connected) {
        if (!Prefs.on(preferences, Prefs.EVENT_HEADPHONES)) return;
        // Bluetooth headphones appear as two routes at once; keep the first one's notice.
        if (connected && current != null && deviceId != device.getId() && current.subtitle.equals("Connected")) return;
        deviceId = device.getId();
        CharSequence name = device.getProductName();
        current = new IslandItem.Builder("audio-route:" + deviceId + (connected ? ":on" : ":off"),
                IslandItem.HEADPHONES)
                .title(name == null || name.length() == 0 ? "Headphones" : name.toString())
                .subtitle(connected ? "Connected" : "Disconnected")
                .accent(connected ? 0 : 0xff98989f)
                .build();
        main.removeCallbacks(expire);
        main.postDelayed(expire, 3_500);
        changed.run();
    }

    private void clear() {
        main.removeCallbacks(expire);
        if (current == null) return;
        current = null;
        changed.run();
    }
}
