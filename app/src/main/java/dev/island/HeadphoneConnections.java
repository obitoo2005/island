package dev.island;

import android.Manifest;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import dev.island.ui.IslandItem;

/**
 * Briefly presents newly attached listening devices and Bluetooth battery level while Island is
 * active, guarding Bluetooth metadata access behind runtime BLUETOOTH_CONNECT permission.
 */
public final class HeadphoneConnections {
    /** System broadcast action emitted when a bonded Bluetooth accessory updates battery level. */
    private static final String ACTION_BATTERY_LEVEL_CHANGED =
            "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED";
    private static final String EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL";
    private static final long TRANSIENT_MS = 2_200L;

    private final Context context;
    private final AudioManager audio;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable expire = this::clear;
    private AudioDeviceCallback callback;
    private boolean btRegistered;
    private IslandItem current;
    private int deviceId;
    private int lastBatteryLevel = -1;
    private String lastBtName;

    private final BroadcastReceiver btReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            if (!btRegistered || intent == null) {
                return;
            }
            if (ACTION_BATTERY_LEVEL_CHANGED.equals(intent.getAction())) {
                int level = intent.getIntExtra(EXTRA_BATTERY_LEVEL, -1);
                if (level >= 0 && level <= 100) {
                    lastBatteryLevel = level;
                    BluetoothDevice dev = parcelableDevice(intent);
                    if (dev != null) {
                        String btName = safeDeviceName(dev);
                        if (!btName.isEmpty()) {
                            lastBtName = btName;
                        }
                    }
                    if (current != null) {
                        show(current.title, level, deviceId);
                    }
                }
            } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(intent.getAction())) {
                lastBatteryLevel = -1;
                lastBtName = null;
                changed.run();
            }
        }
    };

    public HeadphoneConnections(Context context, Runnable changed) {
        this.context = context.getApplicationContext();
        audio = context.getSystemService(AudioManager.class);
        this.changed = changed;
    }

    public IslandItem current() {
        return current;
    }

    /** Returns the active headphone/Bluetooth output label for the expanded media route pill. */
    public String activeRouteLabel() {
        if (audio == null) {
            return "Speaker";
        }
        AudioDeviceInfo[] outputs = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
        for (AudioDeviceInfo device : outputs) {
            if (device.isSink() && isHeadphone(device.getType())) {
                CharSequence name = device.getProductName();
                if (name != null && name.length() > 0) {
                    return name.toString();
                }
                if (lastBtName != null && !lastBtName.isEmpty()) {
                    return lastBtName;
                }
                return isBluetooth(device.getType()) ? "Bluetooth" : "Headphones";
            }
        }
        return "Speaker";
    }

    public void setWatching(boolean active) {
        if (audio == null || active == (callback != null)) return;
        if (!active) {
            audio.unregisterAudioDeviceCallback(callback);
            callback = null;
            unregisterBt();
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
            }

            @Override public void onAudioDevicesRemoved(AudioDeviceInfo[] devices) {
                if (callback != this) return;
                boolean routeChanged = false;
                for (AudioDeviceInfo device : devices) {
                    if (current != null && device.getId() == deviceId) {
                        clear();
                        return;
                    }
                    if (device.isSink() && isHeadphone(device.getType())) {
                        routeChanged = true;
                    }
                }
                if (routeChanged) {
                    changed.run();
                }
            }
        };
        audio.registerAudioDeviceCallback(callback, main);
        registerBt();
    }

    private void registerBt() {
        if (btRegistered) return;
        IntentFilter filter = new IntentFilter(ACTION_BATTERY_LEVEL_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(btReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            context.registerReceiver(btReceiver, filter);
        }
        btRegistered = true;
    }

    private void unregisterBt() {
        if (!btRegistered) return;
        btRegistered = false;
        try {
            context.unregisterReceiver(btReceiver);
        } catch (IllegalArgumentException ignored) {
            // Already unregistered.
        }
    }

    private static boolean isHeadphone(int type) {
        return type == AudioDeviceInfo.TYPE_WIRED_HEADSET || type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                || type == AudioDeviceInfo.TYPE_USB_HEADSET || type == AudioDeviceInfo.TYPE_BLE_HEADSET
                || type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                || type == AudioDeviceInfo.TYPE_HEARING_AID;
    }

    private static boolean isBluetooth(int type) {
        return type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                || type == AudioDeviceInfo.TYPE_BLE_HEADSET;
    }

    private String safeDeviceName(BluetoothDevice device) {
        if (context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            return "";
        }
        try {
            String name = device.getName();
            return name == null ? "" : name;
        } catch (SecurityException denied) {
            return "";
        }
    }

    @SuppressWarnings("deprecation")
    private static BluetoothDevice parcelableDevice(Intent intent) {
        if (Build.VERSION.SDK_INT >= 33) {
            return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class);
        }
        return intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
    }

    private void show(AudioDeviceInfo device) {
        CharSequence name = device.getProductName();
        String title = name != null && name.length() > 0 ? name.toString()
                : (lastBtName != null && !lastBtName.isEmpty() ? lastBtName : "Headphones");
        int battery = isBluetooth(device.getType()) ? lastBatteryLevel : -1;
        show(title, battery, device.getId());
    }

    private void show(String title, int battery, int id) {
        deviceId = id;
        String subtitle = battery >= 0 && battery <= 100 ? battery + "%" : "Connected";
        current = new IslandItem.Builder("audio-route:" + deviceId, IslandItem.HEADPHONES)
                .relevance(IslandItem.PRIORITY_TRANSIENT)
                .title(title)
                .subtitle(subtitle)
                .level(battery)
                .build();
        main.removeCallbacks(expire);
        main.postDelayed(expire, TRANSIENT_MS);
        changed.run();
    }

    private void clear() {
        main.removeCallbacks(expire);
        if (current == null) return;
        current = null;
        changed.run();
    }
}
