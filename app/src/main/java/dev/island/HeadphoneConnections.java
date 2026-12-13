package dev.island;

import android.content.Context;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;

import dev.island.ui.IslandItem;

/** Briefly presents a newly attached listening device while Island is active. */
public final class HeadphoneConnections {
    private final AudioManager audio;
    private final Context context;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable expire = this::clear;
    private AudioDeviceCallback callback;
    private IslandItem current;
    private int deviceId;

    public HeadphoneConnections(Context context, Runnable changed) {
        this.context = context;
        audio = context.getSystemService(AudioManager.class);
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
                        show(device);
                        return;
                    }
                }
                changed.run();
            }

            @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] devices) {
                if (callback != this) return;
                for (AudioDeviceInfo device : devices) {
                    if (device.getId() == deviceId && current != null) clear();
                }
                changed.run();
            }
        };
        audio.registerAudioDeviceCallback(callback, main);
    }

    private static boolean isHeadphone(int type) {
        return type == AudioDeviceInfo.TYPE_WIRED_HEADSET || type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                || type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_BLE_HEADSET
                || type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_HEARING_AID;
    }

    private void show(AudioDeviceInfo device) {
        deviceId = device.getId();
        CharSequence name = device.getProductName();
        current = new IslandItem.Builder("audio-route:" + deviceId, IslandItem.HEADPHONES)
                .title(name == null || name.length() == 0 ? context.getString(R.string.headphones) : name.toString())
                .subtitle(context.getString(R.string.connected))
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
