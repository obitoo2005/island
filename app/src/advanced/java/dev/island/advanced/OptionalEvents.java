package dev.island.advanced;

import android.Manifest;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.telephony.PhoneStateListener;
import android.telephony.TelephonyCallback;
import android.telephony.TelephonyManager;

import java.util.concurrent.Executor;

import dev.island.IslandConfig;
import dev.island.R;
import dev.island.ui.IslandItem;

/**
 * Banners that need an optional permission: Wi-Fi joining or leaving, a Bluetooth audio device
 * with its name and battery, and the end of a call measured by Android's own call state. Each is
 * off until the person turns it on in settings, which is also where its permission is asked
 * for. Everything is a callback or a broadcast; nothing is polled, stored or sent anywhere.
 */
public final class OptionalEvents {
    public static final String WIFI = "event_wifi";
    public static final String BLUETOOTH = "event_bluetooth";
    public static final String CALLS = "event_call_state";
    /** Android 15 and later: Android says when the island's own window is in a screen recording. */
    public static final String SCREEN_CAPTURE = "event_screen_capture";

    private static final String BATTERY_CHANGED = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED";
    private static final String BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL";
    private static final long SHOW = 3_000L;
    /** Callbacks that arrive this soon after registering only report the state as it already was. */
    private static final long SETTLE = 1_500L;

    private static Context app;
    private static Runnable changed = () -> {};
    private static IslandItem current;
    private static boolean watching, bluetoothRegistered, wifiRegistered;
    private static long watchingSince;
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Runnable clear = () -> {
        current = null;
        changed.run();
    };

    // Screen recording needs the service's own window manager, since Android reports only whether
    // this app's windows are captured. It runs with the service while the event is on.
    private static android.view.WindowManager windows;
    private static java.util.function.Consumer<Integer> capture;
    private static IslandItem recording;

    // Call state runs for as long as the island's service does, because calls start while locked.
    private static Object callListener;
    private static long offHookSince = -1;

    private OptionalEvents() {}

    public static boolean granted(Context context, String permission) {
        return context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }

    /** The runtime permission a feature needs on this phone, or null when it needs none. */
    public static String permissionFor(String feature) {
        switch (feature) {
            case BLUETOOTH: return Build.VERSION.SDK_INT >= 31 ? Manifest.permission.BLUETOOTH_CONNECT : null;
            case CALLS: return Build.VERSION.SDK_INT >= 31 ? Manifest.permission.READ_PHONE_STATE : null;
            case CallerDetails.CONTACTS: return Manifest.permission.READ_CONTACTS;
            case CallerDetails.CALL_LOG: return Manifest.permission.READ_CALL_LOG;
            default: return null;
        }
    }

    public static boolean ready(Context context, String feature) {
        String permission = permissionFor(feature);
        return IslandConfig.prefs(context).getBoolean(feature, false)
                && (permission == null || granted(context, permission));
    }

    public static IslandItem current() {
        return current != null ? current : recording;
    }

    /** True while Android's call state decides when "Call ended" shows. */
    public static boolean handlesCallEnded() {
        return callListener != null;
    }

    /** Starts the call state listener with the island's service, when it is on and allowed. */
    public static void attach(Context context) {
        app = context.getApplicationContext();
        windows = context.getSystemService(android.view.WindowManager.class);
        syncCalls();
        syncCapture();
    }

    public static void detach() {
        stopCalls();
        stopCapture();
        windows = null;
        watch(false, null);
    }

    /** Called again after a setting or a permission changes. */
    public static void refresh(Context context) {
        if (app == null) app = context.getApplicationContext();
        syncCalls();
        syncCapture();
        if (watching) {
            Runnable callback = changed;
            watch(false, null);
            watch(true, callback);
        }
    }

    /** Wi-Fi and Bluetooth listen only while the island shows live activities. */
    public static void watch(boolean on, Runnable onChange) {
        if (app == null) return;
        if (on && !watching) {
            watching = true;
            watchingSince = SystemClock.elapsedRealtime();
            changed = onChange == null ? () -> {} : onChange;
            if (ready(app, WIFI)) registerWifi();
            if (ready(app, BLUETOOTH)) registerBluetooth();
        } else if (!on && watching) {
            watching = false;
            levels.clear();
            if (wifiRegistered) {
                ConnectivityManager connectivity = app.getSystemService(ConnectivityManager.class);
                try {
                    if (connectivity != null) connectivity.unregisterNetworkCallback(wifi);
                } catch (RuntimeException notRegistered) {
                    // Already gone.
                }
                wifiRegistered = false;
            }
            if (bluetoothRegistered) {
                try {
                    app.unregisterReceiver(bluetooth);
                } catch (RuntimeException notRegistered) {
                    // Already gone.
                }
                bluetoothRegistered = false;
            }
            main.removeCallbacks(clear);
            current = null;
        }
    }

    /** True on phones where Android can report screen recording to an app. */
    public static boolean captureSupported() {
        return Build.VERSION.SDK_INT >= 35;
    }

    private static void syncCapture() {
        boolean wanted = app != null && windows != null && captureSupported()
                && IslandConfig.prefs(app).getBoolean(SCREEN_CAPTURE, false);
        if (wanted && capture == null) startCapture();
        else if (!wanted && capture != null) stopCapture();
    }

    @android.annotation.TargetApi(35)
    private static void startCapture() {
        java.util.function.Consumer<Integer> listener = new java.util.function.Consumer<Integer>() {
            @Override public void accept(Integer state) {
                if (capture == this && state != null) captureChanged(state);
            }
        };
        try {
            int now = windows.addScreenRecordingCallback(main::post, listener);
            capture = listener;
            captureChanged(now);
        } catch (RuntimeException unavailable) {
            capture = null;
        }
    }

    @android.annotation.TargetApi(35)
    private static void stopCapture() {
        if (capture != null && windows != null) {
            try {
                windows.removeScreenRecordingCallback(capture);
            } catch (RuntimeException gone) {
                // The window manager went with the service.
            }
        }
        capture = null;
        if (recording != null) {
            recording = null;
            changed.run();
        }
    }

    @android.annotation.TargetApi(35)
    private static void captureChanged(int state) {
        if (capture == null && state != android.view.WindowManager.SCREEN_RECORDING_STATE_NOT_VISIBLE) return;
        boolean visible = state == android.view.WindowManager.SCREEN_RECORDING_STATE_VISIBLE;
        if (visible == (recording != null)) return;
        recording = visible ? new IslandItem.Builder("optional:capture", "recording")
                .title(app.getString(R.string.event_screen_capture))
                .subtitle(app.getString(R.string.event_screen_capture_detail))
                .clock(SystemClock.elapsedRealtime(), false)
                .accent(0xffff453a).build() : null;
        changed.run();
    }

    private static boolean settling() {
        return SystemClock.elapsedRealtime() - watchingSince < SETTLE;
    }

    private static void show(IslandItem item) {
        current = item;
        main.removeCallbacks(clear);
        main.postDelayed(clear, SHOW);
        changed.run();
    }

    // Wi-Fi: ACCESS_NETWORK_STATE is granted at install and shows no prompt. The network's name
    // would need location access, so the banner says only that Wi-Fi joined or left.
    private static final ConnectivityManager.NetworkCallback wifi = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network network) {
            main.post(() -> wifiChanged(true));
        }

        @Override public void onLost(Network network) {
            main.post(() -> wifiChanged(false));
        }
    };

    private static void registerWifi() {
        ConnectivityManager connectivity = app.getSystemService(ConnectivityManager.class);
        if (connectivity == null) return;
        try {
            connectivity.registerNetworkCallback(new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), wifi);
            wifiRegistered = true;
        } catch (RuntimeException refused) {
            wifiRegistered = false;
        }
    }

    private static void wifiChanged(boolean joined) {
        if (!watching || settling() || !ready(app, WIFI)) return;
        show(new IslandItem.Builder("system:wifi", IslandItem.SYSTEM)
                .title(app.getString(joined ? R.string.event_wifi_on : R.string.event_wifi_off))
                .accent(joined ? 0xff0a84ff : 0xffffffff)
                .symbol(IslandItem.SYMBOL_WIFI)
                .build());
    }

    // Bluetooth: only audio devices, such as headphones, speakers and cars, get a banner.
    private static final java.util.Map<BluetoothDevice,String> levels = new java.util.LinkedHashMap<>();
    public static java.util.List<String> accessoryLevels() {
        if (app == null || !watching || !ready(app, BLUETOOTH)) return java.util.Collections.emptyList();
        return new java.util.ArrayList<>(levels.values());
    }

    private static final BroadcastReceiver bluetooth = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (!watching || !ready(app, BLUETOOTH)) return;
            BluetoothDevice device = device(intent);
            if (device == null || !audio(device)) return;
            String action = intent.getAction();
            int battery = BATTERY_CHANGED.equals(action) ? intent.getIntExtra(BATTERY_LEVEL, -1) : -1;
            boolean connected = !BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action);
            if (BATTERY_CHANGED.equals(action) && (battery < 0 || battery > 100)) return;
            String name = name(device);
            if (!connected) levels.remove(device);
            else if (battery >= 0) levels.put(device, (name.isEmpty() ? app.getString(R.string.event_bluetooth_device) : name) + " · " + battery + "%");
            String state = app.getString(connected ? R.string.event_bluetooth_connected
                    : R.string.event_bluetooth_disconnected);
            IslandItem.Builder b = new IslandItem.Builder("system:bluetooth", IslandItem.SYSTEM)
                    .title(name.isEmpty() ? app.getString(R.string.event_bluetooth_device) : name)
                    .subtitle(battery >= 0 ? state + " · " + battery + "%" : state)
                    .accent(connected ? 0xff0a84ff : 0xffffffff)
                    .symbol(IslandItem.SYMBOL_HEADPHONES);
            if (battery >= 0) b.level(battery);
            show(b.build());
        }
    };

    private static void registerBluetooth() {
        IntentFilter filter = new IntentFilter(BluetoothDevice.ACTION_ACL_CONNECTED);
        filter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        filter.addAction(BATTERY_CHANGED);
        try {
            if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(bluetooth, filter, Context.RECEIVER_NOT_EXPORTED);
            else app.registerReceiver(bluetooth, filter);
            bluetoothRegistered = true;
        } catch (RuntimeException refused) {
            bluetoothRegistered = false;
        }
    }

    @SuppressWarnings("deprecation")
    private static BluetoothDevice device(Intent intent) {
        return Build.VERSION.SDK_INT >= 33
                ? intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice.class)
                : intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
    }

    // Reached only after ready() saw the permission granted; a later withdrawal is caught below.
    @android.annotation.SuppressLint("MissingPermission")
    private static boolean audio(BluetoothDevice device) {
        try {
            BluetoothClass type = device.getBluetoothClass();
            return type != null && type.getMajorDeviceClass() == BluetoothClass.Device.Major.AUDIO_VIDEO;
        } catch (SecurityException withdrawn) {
            return false;
        }
    }

    // Reached only after ready() saw the permission granted; a later withdrawal is caught below.
    @android.annotation.SuppressLint("MissingPermission")
    private static String name(BluetoothDevice device) {
        try {
            String name = device.getName();
            return name == null ? "" : name.trim();
        } catch (SecurityException withdrawn) {
            return "";
        }
    }

    // Call state: answered calls only. Android 10 and 11 report it without a permission; from
    // Android 12 it needs the phone permission, which is asked for only when this is turned on.
    private static void syncCalls() {
        if (app == null) return;
        boolean wanted = ready(app, CALLS);
        if (wanted && callListener == null) startCalls();
        else if (!wanted && callListener != null) stopCalls();
    }

    @SuppressWarnings("deprecation")
    // Reached only after ready() saw the permission granted; a later withdrawal is caught below.
    @android.annotation.SuppressLint("MissingPermission")
    private static void startCalls() {
        TelephonyManager phone = app.getSystemService(TelephonyManager.class);
        if (phone == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 31) {
                CallState listener = new CallState();
                phone.registerTelephonyCallback((Executor) main::post, listener);
                callListener = listener;
            } else {
                PhoneStateListener listener = new PhoneStateListener() {
                    @Override public void onCallStateChanged(int state, String ignored) {
                        callState(state);
                    }
                };
                phone.listen(listener, PhoneStateListener.LISTEN_CALL_STATE);
                callListener = listener;
            }
        } catch (RuntimeException refused) {
            callListener = null;
        }
    }

    @SuppressWarnings("deprecation")
    private static void stopCalls() {
        if (callListener == null || app == null) return;
        TelephonyManager phone = app.getSystemService(TelephonyManager.class);
        try {
            if (phone != null) {
                if (Build.VERSION.SDK_INT >= 31 && callListener instanceof TelephonyCallback) {
                    phone.unregisterTelephonyCallback((TelephonyCallback) callListener);
                } else if (callListener instanceof PhoneStateListener) {
                    phone.listen((PhoneStateListener) callListener, PhoneStateListener.LISTEN_NONE);
                }
            }
        } catch (RuntimeException gone) {
            // The phone service restarted.
        }
        callListener = null;
        offHookSince = -1;
        ringingSince = -1;
    }

    @android.annotation.TargetApi(31)
    private static final class CallState extends TelephonyCallback implements TelephonyCallback.CallStateListener {
        @Override public void onCallStateChanged(int state) {
            callState(state);
        }
    }

    private static long ringingSince = -1;

    private static void callState(int state) {
        long now = SystemClock.elapsedRealtime();
        if (state == TelephonyManager.CALL_STATE_RINGING) {
            if (ringingSince < 0) ringingSince = now;
            return;
        }
        if (state == TelephonyManager.CALL_STATE_OFFHOOK) {
            if (offHookSince < 0) offHookSince = now;
            return;
        }
        if (state != TelephonyManager.CALL_STATE_IDLE) return;
        long since = offHookSince;
        boolean rang = ringingSince >= 0;
        offHookSince = -1;
        ringingSince = -1;
        if (!watching || !ready(app, CALLS)) return;
        long length = since < 0 ? 0 : now - since;
        boolean answered = since >= 0 && length >= 1_000L && length <= 24L * 3_600_000L;
        if (!answered && !rang) return;
        if (!ready(app, CallerDetails.CALL_LOG)) {
            if (answered) show(ended(length, null, null));
            return;
        }
        // Android writes the call log entry a moment after the call ends.
        long endedAt = System.currentTimeMillis();
        long session = watchingSince;
        main.postDelayed(() -> {
            if (!watching || watchingSince != session || !ready(app, CALLS)
                    || ringingSince >= 0 || offHookSince >= 0 || !IslandConfig.unlocked(app)
                    || IslandConfig.privateSharing(app)) return;
            CallerDetails.LastCall last = CallerDetails.lastCall(app, endedAt);
            if (last == null) {
                if (answered) show(ended(length, null, null));
            } else if (answered && !last.missed() && !last.declined()) {
                show(ended(last.seconds * 1_000L, last.who, last.line,
                        last.outgoing() ? R.string.call_outgoing : R.string.call_incoming));
            } else if (last.missed() || last.declined()) {
                String who = last.who == null ? app.getString(R.string.event_call_unknown) : last.who;
                String title = last.declined() ? app.getString(R.string.event_call_declined)
                        : last.missed > 1 ? app.getResources().getQuantityString(R.plurals.event_calls_missed,
                                last.missed, last.missed) : app.getString(R.string.event_call_missed);
                show(new IslandItem.Builder("system:call", IslandItem.SYSTEM)
                        .title(title)
                        .subtitle(join(who, last.line))
                        .accent(0xffff453a)
                        .symbol(IslandItem.SYMBOL_PHONE_DOWN)
                        .build());
            }
        }, 1_200L);
    }

    private static IslandItem ended(long length, String who, String line) {
        return ended(length, who, line, R.string.event_call_ended);
    }

    private static IslandItem ended(long length, String who, String line, int label) {
        return new IslandItem.Builder("system:call", IslandItem.SYSTEM)
                .title(app.getString(label))
                .subtitle(join(who, dev.island.Stopwatch.format(length), line))
                .accent(0xffff453a)
                .symbol(IslandItem.SYMBOL_PHONE_DOWN)
                .build();
    }

    private static String join(String... parts) {
        StringBuilder out = new StringBuilder();
        for (String part : parts) {
            if (part == null || part.isEmpty()) continue;
            if (out.length() > 0) out.append(" \u00b7 ");
            out.append(part);
        }
        return out.toString();
    }
}
