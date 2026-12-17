package dev.island.events;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;

import dev.island.R;
import dev.island.ui.IslandItem;
import dev.island.ui.Symbol;
import dev.island.ui.Symbols;

/**
 * Short notices for changes in the phone's state: Wi-Fi, airplane mode, Do Not Disturb, USB
 * devices, automatic brightness, unlocking and a low battery. Each has its own switch. Only the
 * latest notice shows, for a few seconds.
 */
final class SystemEvents {
    /** Kira's default notice length. */
    private static final long SHOWN = 2_500L;
    private static final long UNLOCK_SHOWN = 1_400L;
    /** Callbacks that report the state at registration arrive within this time and are not news. */
    private static final long SETTLE = 1_500L;
    private static final int GRAY = 0xff98989f;
    private static final int ORANGE = 0xffff9f0a;
    private static final int PURPLE = 0xff8e8cfa;
    private static final int BLUE = 0xff0a84ff;
    private static final int RED = 0xffff453a;
    private static final int YELLOW = 0xffffd60a;
    private static final int GREEN = 0xff30d158;

    private final Context context;
    private final Handler handler;
    private final SharedPreferences preferences;
    private final Runnable changed;
    private final Runnable clear = this::clear;
    private final ConnectivityManager connectivity;
    private IslandItem current;
    private boolean watching;
    private long since;
    private boolean wifiConnected;
    private int lastBattery = -1;
    private boolean lastPlugged;
    private boolean autoBrightness;
    private boolean hotspotOn;
    private static final String HOTSPOT_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED";
    private static final int HOTSPOT_ENABLED = 13;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (action == null) return;
            switch (action) {
                case Intent.ACTION_AIRPLANE_MODE_CHANGED:
                    if (on("notice_airplane")) {
                        boolean state = intent.getBooleanExtra("state", false);
                        show("airplane", text(R.string.notice_airplane), state ? text(R.string.notice_on) : text(R.string.notice_off), Symbols.AIRPLANE,
                                state ? ORANGE : GRAY, SHOWN);
                    }
                    break;
                case UsbManager.ACTION_USB_DEVICE_ATTACHED:
                case UsbManager.ACTION_USB_DEVICE_DETACHED:
                    if (on("notice_usb")) {
                        boolean attached = UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action);
                        UsbDevice device = Build.VERSION.SDK_INT >= 33
                                ? intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice.class)
                                : intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                        String name = device == null ? null : device.getProductName();
                        show("usb", name == null || name.isEmpty() ? text(R.string.notice_usb) : name,
                                attached ? text(R.string.connected) : text(R.string.notice_removed), Symbols.USB, attached ? BLUE : GRAY, SHOWN);
                    }
                    break;
                case Intent.ACTION_BATTERY_CHANGED:
                    battery(intent);
                    break;
                case HOTSPOT_CHANGED: {
                    boolean enabled = intent.getIntExtra("wifi_state", 0) == HOTSPOT_ENABLED;
                    if (enabled == hotspotOn) break;
                    hotspotOn = enabled;
                    // The sticky broadcast repeats the current state on registration; stay quiet then.
                    if (settled() && on("notice_hotspot")) {
                        show("hotspot", text(R.string.notice_hotspot), enabled ? text(R.string.notice_on) : text(R.string.notice_off), Symbols.HOTSPOT,
                                enabled ? GREEN : GRAY, SHOWN);
                    } else {
                        changed.run();
                    }
                    break;
                }
                default:
                    break;
            }
        }
    };

    private final ConnectivityManager.NetworkCallback wifi = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(Network network) {
            handler.post(() -> wifi(true));
        }

        @Override
        public void onLost(Network network) {
            handler.post(() -> wifi(false));
        }
    };

    private final ContentObserver brightness;

    SystemEvents(Context context, Handler handler, SharedPreferences preferences, Runnable changed) {
        this.context = context;
        this.handler = handler;
        this.preferences = preferences;
        this.changed = changed;
        connectivity = context.getSystemService(ConnectivityManager.class);
        brightness = new ContentObserver(handler) {
            @Override
            public void onChange(boolean selfChange) {
                boolean auto = readAutoBrightness();
                if (auto == autoBrightness) return;
                autoBrightness = auto;
                if (on("notice_brightness")) {
                    show("brightness", text(R.string.notice_brightness), auto ? text(R.string.notice_on) : text(R.string.notice_off), Symbols.BRIGHTNESS,
                            auto ? YELLOW : GRAY, SHOWN);
                }
            }
        };
    }

    IslandItem current() {
        return current;
    }

    void setWatching(boolean active) {
        if (active == watching) return;
        watching = active;
        if (!active) {
            context.unregisterReceiver(receiver);
            context.getContentResolver().unregisterContentObserver(brightness);
            if (connectivity != null) {
                try {
                    connectivity.unregisterNetworkCallback(wifi);
                } catch (RuntimeException notRegistered) {
                    // Already gone.
                }
            }
            handler.removeCallbacks(clear);
            current = null;
            return;
        }
        since = SystemClock.elapsedRealtime();
        lastBattery = -1;
        autoBrightness = readAutoBrightness();
        IntentFilter filter = new IntentFilter(Intent.ACTION_AIRPLANE_MODE_CHANGED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
        filter.addAction(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(HOTSPOT_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }
        context.getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS_MODE), false, brightness);
        if (connectivity != null) {
            wifiConnected = false;
            try {
                connectivity.registerNetworkCallback(new NetworkRequest.Builder()
                        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), wifi);
            } catch (RuntimeException unavailable) {
                // Without the network permission the notice simply never shows.
            }
        }
    }

    /** While the hotspot is on, a small activity that stays on the island. */
    IslandItem hotspot() {
        if (!watching || !hotspotOn || !on("notice_hotspot")) return null;
        return new IslandItem.Builder("hotspot", IslandItem.ACTIVITY)
                .title(text(R.string.notice_hotspot))
                .subtitle(text(R.string.notice_hotspot_detail))
                .glyph(new Symbol(Symbols.HOTSPOT))
                .accent(GREEN)
                .open(hotspotSettings())
                .build();
    }

    private android.app.PendingIntent hotspotSettings() {
        Intent intent = new Intent("android.settings.TETHER_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return android.app.PendingIntent.getActivity(context, 40, intent,
                android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** A wallet app said a payment went through. */
    void paid(String detail) {
        if (watching && on("notice_pay")) {
            show("paid", text(R.string.notice_paid), detail, Symbols.CHECK, GREEN, 3_500L);
        }
    }

    /** Called by the notification listener, which hears about Do Not Disturb first. */
    void doNotDisturb(int filter) {
        if (!watching || !on("notice_dnd") || filter == NotificationManager.INTERRUPTION_FILTER_UNKNOWN) {
            return;
        }
        boolean quiet = filter != NotificationManager.INTERRUPTION_FILTER_ALL;
        show("dnd", text(R.string.notice_dnd), quiet ? text(R.string.notice_on) : text(R.string.notice_off), Symbols.MOON, quiet ? PURPLE : GRAY, SHOWN);
    }

    void unlocked() {
        if (watching && on("notice_unlock")) {
            if (on("face_unlock")) {
                // A Face ID style sequence: the face frame first, then a green check in its place.
                String id = "event:face:" + SystemClock.elapsedRealtime();
                showAs(id, "", "", Symbols.FACE, 0xffffffff, UNLOCK_SHOWN + 700L);
                handler.postDelayed(() -> {
                    if (current != null && current.id.equals(id)) {
                        showAs(id, text(R.string.notice_unlocked), "", Symbols.CHECK, GREEN, UNLOCK_SHOWN);
                    }
                }, 650L);
                return;
            }
            show("unlock", text(R.string.notice_unlocked), "", Symbols.LOCK_OPEN, 0xffffffff, UNLOCK_SHOWN);
        }
    }

    /** Power was disconnected. The charger's own notice covers connecting. */
    void unplugged(int level) {
        if (watching && on("show_charging")) {
            show("unplugged", text(R.string.notice_unplugged), level >= 0 ? level + "%" : "", Symbols.BATTERY, GRAY, SHOWN);
        }
    }

    private void wifi(boolean connected) {
        if (!watching || connected == wifiConnected) return;
        wifiConnected = connected;
        if (!settled() || !on("notice_wifi")) return;
        show("wifi", text(R.string.notice_wifi), connected ? text(R.string.connected) : text(R.string.notice_disconnected),
                connected ? Symbols.WIFI : Symbols.WIFI_OFF, connected ? BLUE : GRAY, SHOWN);
    }

    private void battery(Intent intent) {
        int raw = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (raw < 0 || scale <= 0) return;
        int level = Math.round(100f * raw / scale);
        boolean plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        int before = lastBattery;
        boolean wasPlugged = lastPlugged;
        lastBattery = level;
        lastPlugged = plugged;
        if (before < 0 || plugged || wasPlugged || level >= before || !on("notice_low_battery")) return;
        for (int threshold : new int[] {20, 10, 5}) {
            if (before > threshold && level <= threshold) {
                show("low-battery", text(R.string.notice_low_battery), level + "%", Symbols.BATTERY, RED, 4_000L);
                return;
            }
        }
    }

    private boolean readAutoBrightness() {
        return Settings.System.getInt(context.getContentResolver(), Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC;
    }

    private String text(int id) {
        return context.getString(id);
    }

    private boolean settled() {
        return SystemClock.elapsedRealtime() - since > SETTLE;
    }

    /** Every notice is on by default except Unlocked, which some people find busy. */
    private boolean on(String key) {
        return preferences.getBoolean(key, !"notice_unlock".equals(key));
    }

    private void show(String id, String title, String detail, int symbol, int color, long duration) {
        // A new id each time replays the entrance, as the ringer's bell does.
        showAs("event:" + id + ":" + SystemClock.elapsedRealtime(), title, detail, symbol, color, duration);
    }

    /** Shows a notice under a fixed id, so a second call changes it in place. */
    private void showAs(String itemId, String title, String detail, int symbol, int color, long duration) {
        current = new IslandItem.Builder(itemId, IslandItem.NOTICE)
                .title(title)
                .subtitle(detail)
                .glyph(new Symbol(symbol))
                .accent(color)
                .build();
        handler.removeCallbacks(clear);
        handler.postDelayed(clear, duration);
        changed.run();
    }

    private void clear() {
        handler.removeCallbacks(clear);
        if (current == null) return;
        current = null;
        changed.run();
    }
}
