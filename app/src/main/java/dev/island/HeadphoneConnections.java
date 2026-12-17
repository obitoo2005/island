package dev.island;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.util.HashMap;
import java.util.Map;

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
    private String deviceAddress = "";
    private final Context context;
    /** Battery levels that Bluetooth headphones last reported, by their address. */
    private final Map<String, Integer> batteries = new HashMap<>();
    private static final String BATTERY_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED";
    private static final String EXTRA_BATTERY = "android.bluetooth.device.extra.BATTERY_LEVEL";
    private static final String EXTRA_DEVICE = "android.bluetooth.device.extra.DEVICE";
    private boolean listeningForBattery;
    private final BroadcastReceiver battery = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            android.bluetooth.BluetoothDevice device = Build.VERSION.SDK_INT >= 33
                    ? intent.getParcelableExtra(EXTRA_DEVICE, android.bluetooth.BluetoothDevice.class)
                    : intent.getParcelableExtra(EXTRA_DEVICE);
            int level = intent.getIntExtra(EXTRA_BATTERY, -1);
            if (device == null || level < 0 || level > 100) return;
            String address = device.getAddress();
            batteries.put(address, level);
            if (current != null && address.equals(deviceAddress) && current.subtitle.startsWith("Connected")) {
                // The level often arrives a moment after the connection: add it to the notice.
                current = new IslandItem.Builder(current).subtitle("Connected · " + level + "%").level(level).build();
                changed.run();
            }
        }
    };

    public HeadphoneConnections(Context context, SharedPreferences preferences, Runnable changed) {
        audio = context.getSystemService(AudioManager.class);
        this.context = context;
        this.preferences = preferences;
        this.changed = changed;
    }

    public IslandItem current() {
        return current;
    }

    public void setWatching(boolean active) {
        if (audio == null || active == (callback != null)) return;
        if (!active) {
            if (listeningForBattery) {
                context.unregisterReceiver(battery);
                listeningForBattery = false;
            }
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
        if (Prefs.on(preferences, Prefs.HEADSET_BATTERY)
                && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED) {
            IntentFilter filter = new IntentFilter(BATTERY_CHANGED);
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(battery, filter, Context.RECEIVER_EXPORTED);
            } else {
                context.registerReceiver(battery, filter);
            }
            listeningForBattery = true;
        }
    }

    private static boolean isHeadphone(int type) {
        return type == AudioDeviceInfo.TYPE_WIRED_HEADSET || type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                || type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_BLE_HEADSET
                || type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_HEARING_AID;
    }

    private void show(AudioDeviceInfo device, boolean connected) {
        if (!Prefs.on(preferences, Prefs.EVENT_HEADPHONES)) return;
        // Bluetooth headphones appear as two routes at once; keep the first one's notice.
        if (connected && current != null && deviceId != device.getId() && current.subtitle.startsWith("Connected")) return;
        deviceId = device.getId();
        deviceAddress = device.getAddress() == null ? "" : device.getAddress();
        Integer charge = connected ? batteries.get(deviceAddress) : null;
        CharSequence name = device.getProductName();
        current = new IslandItem.Builder("audio-route:" + deviceId + (connected ? ":on" : ":off"),
                IslandItem.HEADPHONES)
                .title(name == null || name.length() == 0 ? "Headphones" : name.toString())
                .subtitle(connected ? (charge == null ? "Connected" : "Connected · " + charge + "%") : "Disconnected")
                .level(charge == null ? -1 : charge)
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
