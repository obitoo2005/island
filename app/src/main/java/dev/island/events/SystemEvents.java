package dev.island.events;

import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.hardware.camera2.CameraManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.PowerManager;

import java.util.HashMap;

import dev.island.R;
import dev.island.ui.IslandItem;

/**
 * Short system state changes shown as banners: Do Not Disturb, battery, Battery Saver, flashlight,
 * airplane mode and NFC, and the end of a call or a recording that the island was showing. Every
 * signal here is a broadcast, a callback or a notification the island already had, so none needs
 * a permission.
 * Nothing is polled; the receivers run only while the island is showing.
 */
public final class SystemEvents {
    public static final String DND = "event_dnd";
    public static final String BATTERY_LOW = "event_battery_low";
    public static final String BATTERY_FULL = "event_battery_full";
    public static final String UNPLUGGED = "event_unplugged";
    public static final String SAVER = "event_saver";
    public static final String FLASHLIGHT = "event_flashlight";
    public static final String AIRPLANE = "event_airplane";
    public static final String NFC = "event_nfc";
    public static final String CALL_ENDED = "event_call_ended";
    public static final String RECORDING_STOPPED = "event_recording_stopped";
    public static final String INSTALLS = "event_installs";
    public static final String DISPLAYS = "event_displays";
    /** Every per-event setting, with its default. */
    static final String[] KEYS = {DND, BATTERY_LOW, BATTERY_FULL, UNPLUGGED, SAVER, FLASHLIGHT, AIRPLANE, NFC,
            CALL_ENDED, RECORDING_STOPPED, INSTALLS, DISPLAYS};

    /** The noisier events start off. */
    public static boolean defaultFor(String key) {
        return !NFC.equals(key) && !INSTALLS.equals(key) && !DISPLAYS.equals(key);
    }

    private static final String NFC_STATE_CHANGED = "android.nfc.action.ADAPTER_STATE_CHANGED";
    private static final String NFC_STATE = "android.nfc.extra.ADAPTER_STATE";
    private static final int NFC_OFF = 1;
    private static final int NFC_ON = 3;
    private static final long SHOW = 3_000L;

    static final int INDIGO = 0xff5e5ce6;
    static final int RED = 0xffff453a;
    static final int GREEN = 0xff30d158;
    static final int YELLOW = 0xffffd60a;
    static final int ORANGE = 0xffff9f0a;
    static final int BLUE = 0xff0a84ff;
    static final int WHITE = 0xffffffff;

    private final Context context;
    private final SharedPreferences preferences;
    private final Handler main;
    private final Runnable changed;
    private final Runnable clear;
    private final BatteryWatch battery = new BatteryWatch();
    private final HashMap<String, Boolean> torches = new HashMap<>();
    private IslandItem current;
    private boolean watching;
    private boolean torchRegistered;
    private boolean installsRegistered;
    private boolean displaysRegistered;
    /** Sessions that started while watching, so an update already under way is not announced midway. */
    private final android.util.SparseArray<String> installs = new android.util.SparseArray<>();

    /**
     * App installs and updates, from Android's install sessions: the app's name and progress only.
     * Only sessions that Android shares with Andronymic are seen; many phones share only some.
     */
    private final android.content.pm.PackageInstaller.SessionCallback sessions =
            new android.content.pm.PackageInstaller.SessionCallback() {
        @Override public void onCreated(int id) {
            android.content.pm.PackageInstaller.SessionInfo info = info(id);
            if (info == null || context.getPackageName().equals(info.getInstallerPackageName())) return;
            CharSequence label = info.getAppLabel();
            installs.put(id, label == null ? "" : label.toString());
        }

        @Override public void onBadgingChanged(int id) {
            if (installs.indexOfKey(id) < 0) return;
            android.content.pm.PackageInstaller.SessionInfo info = info(id);
            CharSequence label = info == null ? null : info.getAppLabel();
            if (label != null) installs.put(id, label.toString());
        }

        @Override public void onActiveChanged(int id, boolean active) {}

        @Override public void onProgressChanged(int id, float progress) {
            String name = installs.get(id);
            if (name == null || !wanted(INSTALLS)) return;
            int percent = Math.max(0, Math.min(100, Math.round(progress * 100f)));
            show(new IslandItem.Builder("system:install", IslandItem.SYSTEM)
                    .title(name.isEmpty() ? context.getString(R.string.event_installing)
                            : context.getString(R.string.event_installing_app, name))
                    .subtitle(percent + "%")
                    .level(percent)
                    .accent(BLUE)
                    .symbol(IslandItem.SYMBOL_TRANSFER)
                    .build());
        }

        @Override public void onFinished(int id, boolean success) {
            String name = installs.get(id);
            installs.remove(id);
            if (name == null || !wanted(INSTALLS)) return;
            show(new IslandItem.Builder("system:install", IslandItem.SYSTEM)
                    .title(name.isEmpty() ? context.getString(success ? R.string.event_installed : R.string.event_install_failed)
                            : context.getString(success ? R.string.event_installed_app : R.string.event_install_failed_app, name))
                    .accent(success ? GREEN : RED)
                    .symbol(success ? IslandItem.SYMBOL_CHECK : IslandItem.SYMBOL_TRANSFER)
                    .build());
        }
    };

    /** A wireless display, cast screen or wired monitor that Android lists for every app. */
    private final android.hardware.display.DisplayManager.DisplayListener displays =
            new android.hardware.display.DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) {
            displayChanged(id, true);
        }

        @Override public void onDisplayRemoved(int id) {
            displayChanged(id, false);
        }

        @Override public void onDisplayChanged(int id) {}
    };
    private final android.util.SparseArray<String> shownDisplays = new android.util.SparseArray<>();

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent intent) {
            if (!watching || isInitialStickyBroadcast()) {
                if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) battery.prime(read(intent));
                return;
            }
            handle(intent);
        }
    };

    private final CameraManager.TorchCallback torch = new CameraManager.TorchCallback() {
        @Override
        public void onTorchModeChanged(String cameraId, boolean enabled) {
            // The first callback for each camera reports its current state, not a change.
            Boolean before = torches.put(cameraId, enabled);
            if (before == null || before == enabled || !watching) return;
            if (!wanted(FLASHLIGHT)) return;
            show(new IslandItem.Builder("system:flashlight", IslandItem.SYSTEM)
                    .title(context.getString(R.string.event_flashlight))
                    .subtitle(context.getString(enabled ? R.string.event_on : R.string.event_off))
                    .accent(enabled ? YELLOW : WHITE)
                    .symbol(IslandItem.SYMBOL_FLASHLIGHT)
                    .build());
        }

        @Override
        public void onTorchModeUnavailable(String cameraId) {
            torches.remove(cameraId);
        }
    };

    SystemEvents(Context context, SharedPreferences preferences, Handler main, Runnable changed) {
        this.context = context;
        this.preferences = preferences;
        this.main = main;
        this.changed = changed;
        this.clear = () -> {
            current = null;
            changed.run();
        };
    }

    IslandItem current() {
        return current;
    }

    void setWatching(boolean watch) {
        if (watch == watching) return;
        watching = watch;
        if (watch) {
            IntentFilter filter = new IntentFilter(NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED);
            filter.addAction(Intent.ACTION_BATTERY_CHANGED);
            filter.addAction(Intent.ACTION_BATTERY_LOW);
            filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
            filter.addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED);
            filter.addAction(Intent.ACTION_AIRPLANE_MODE_CHANGED);
            filter.addAction(NFC_STATE_CHANGED);
            Intent sticky;
            if (Build.VERSION.SDK_INT >= 33) {
                sticky = context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                sticky = context.registerReceiver(receiver, filter);
            }
            if (sticky != null) battery.prime(read(sticky));
            if (preferences.getBoolean(INSTALLS, false)) {
                try {
                    context.getPackageManager().getPackageInstaller().registerSessionCallback(sessions, main);
                    installsRegistered = true;
                } catch (RuntimeException unavailable) {
                    installsRegistered = false;
                }
            }
            android.hardware.display.DisplayManager manager =
                    context.getSystemService(android.hardware.display.DisplayManager.class);
            if (manager != null && preferences.getBoolean(DISPLAYS, false)) {
                shownDisplays.clear();
                for (android.view.Display d : manager.getDisplays(
                        android.hardware.display.DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
                    shownDisplays.put(d.getDisplayId(), String.valueOf(d.getName()));
                }
                manager.registerDisplayListener(displays, main);
                displaysRegistered = true;
            }
            CameraManager cameras = context.getSystemService(CameraManager.class);
            if (cameras != null && preferences.getBoolean(FLASHLIGHT, true)) {
                torches.clear();
                try {
                    cameras.registerTorchCallback(torch, main);
                    torchRegistered = true;
                } catch (RuntimeException unavailable) {
                    torchRegistered = false;
                }
            }
        } else {
            try { context.unregisterReceiver(receiver); }
            catch (IllegalArgumentException alreadyGone) { /* never registered */ }
            if (torchRegistered) {
                CameraManager cameras = context.getSystemService(CameraManager.class);
                if (cameras != null) cameras.unregisterTorchCallback(torch);
                torchRegistered = false;
            }
            torches.clear();
            if (installsRegistered) {
                context.getPackageManager().getPackageInstaller().unregisterSessionCallback(sessions);
                installsRegistered = false;
            }
            installs.clear();
            if (displaysRegistered) {
                android.hardware.display.DisplayManager manager =
                        context.getSystemService(android.hardware.display.DisplayManager.class);
                if (manager != null) manager.unregisterDisplayListener(displays);
                displaysRegistered = false;
            }
            shownDisplays.clear();
            main.removeCallbacks(clear);
            current = null;
        }
    }

    private void handle(Intent intent) {
        String action = intent.getAction();
        if (action == null) return;
        switch (action) {
            case NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED: {
                if (!wanted(DND)) return;
                NotificationManager notifications = context.getSystemService(NotificationManager.class);
                int filter = notifications == null ? NotificationManager.INTERRUPTION_FILTER_UNKNOWN
                        : notifications.getCurrentInterruptionFilter();
                if (filter == NotificationManager.INTERRUPTION_FILTER_UNKNOWN) return;
                boolean on = filter != NotificationManager.INTERRUPTION_FILTER_ALL;
                show(new IslandItem.Builder("system:dnd", IslandItem.SYSTEM)
                        .title(context.getString(R.string.event_dnd))
                        .subtitle(context.getString(on ? R.string.event_on : R.string.event_off))
                        .accent(on ? INDIGO : WHITE)
                        .symbol(IslandItem.SYMBOL_MOON)
                        .build());
                break;
            }
            case Intent.ACTION_BATTERY_CHANGED: {
                int event = battery.update(read(intent));
                if (event == BatteryWatch.CRITICAL && wanted(BATTERY_LOW)) {
                    showBattery("system:battery", R.string.event_battery_critical, battery.level(), RED);
                } else if (event == BatteryWatch.FULL && wanted(BATTERY_FULL)) {
                    showBattery("system:battery", R.string.event_battery_full, battery.level(), GREEN);
                }
                break;
            }
            case Intent.ACTION_BATTERY_LOW:
                if (battery.low() && wanted(BATTERY_LOW)) {
                    showBattery("system:battery", R.string.event_battery_low, battery.level(), RED);
                }
                break;
            case Intent.ACTION_POWER_DISCONNECTED:
                battery.unplugged();
                if (wanted(UNPLUGGED)) {
                    showBattery("system:battery", R.string.event_unplugged, battery.level(), WHITE);
                }
                break;
            case PowerManager.ACTION_POWER_SAVE_MODE_CHANGED: {
                if (!wanted(SAVER)) return;
                PowerManager power = context.getSystemService(PowerManager.class);
                boolean on = power != null && power.isPowerSaveMode();
                showBattery("system:saver", on ? R.string.event_saver_on : R.string.event_saver_off,
                        battery.level(), on ? YELLOW : WHITE);
                break;
            }
            case Intent.ACTION_AIRPLANE_MODE_CHANGED: {
                if (!wanted(AIRPLANE) || !intent.hasExtra("state")) return;
                boolean on = intent.getBooleanExtra("state", false);
                show(new IslandItem.Builder("system:airplane", IslandItem.SYSTEM)
                        .title(context.getString(R.string.event_airplane))
                        .subtitle(context.getString(on ? R.string.event_on : R.string.event_off))
                        .accent(on ? ORANGE : WHITE)
                        .symbol(IslandItem.SYMBOL_AIRPLANE)
                        .build());
                break;
            }
            case NFC_STATE_CHANGED: {
                int state = intent.getIntExtra(NFC_STATE, 0);
                if (!wanted(NFC) || state != NFC_ON && state != NFC_OFF) return;
                show(new IslandItem.Builder("system:nfc", IslandItem.SYSTEM)
                        .title(context.getString(R.string.event_nfc))
                        .subtitle(context.getString(state == NFC_ON ? R.string.event_on : R.string.event_off))
                        .accent(state == NFC_ON ? BLUE : WHITE)
                        .symbol(IslandItem.SYMBOL_NFC)
                        .build());
                break;
            }
            default:
                break;
        }
    }

    private android.content.pm.PackageInstaller.SessionInfo info(int id) {
        try {
            return context.getPackageManager().getPackageInstaller().getSessionInfo(id);
        } catch (RuntimeException gone) {
            return null;
        }
    }

    /** Announces a presentation display as it connects and leaves, by the name Android gives it. */
    private void displayChanged(int id, boolean added) {
        if (!watching || !wanted(DISPLAYS)) return;
        if (added) {
            android.hardware.display.DisplayManager manager =
                    context.getSystemService(android.hardware.display.DisplayManager.class);
            android.view.Display display = manager == null ? null : manager.getDisplay(id);
            if (display == null || id == android.view.Display.DEFAULT_DISPLAY
                    || (display.getFlags() & android.view.Display.FLAG_PRESENTATION) == 0
                    || (display.getFlags() & android.view.Display.FLAG_PRIVATE) != 0) return;
            String name = String.valueOf(display.getName());
            shownDisplays.put(id, name);
            show(new IslandItem.Builder("system:display", IslandItem.SYSTEM)
                    .title(context.getString(R.string.event_display_on))
                    .subtitle(name)
                    .accent(BLUE)
                    .symbol(IslandItem.SYMBOL_WIFI)
                    .build());
        } else {
            String name = shownDisplays.get(id);
            shownDisplays.remove(id);
            if (name == null) return;
            show(new IslandItem.Builder("system:display", IslandItem.SYSTEM)
                    .title(context.getString(R.string.event_display_off))
                    .subtitle(name)
                    .accent(WHITE)
                    .symbol(IslandItem.SYMBOL_WIFI)
                    .build());
        }
    }

    private boolean wanted(String key) {
        return preferences.getBoolean("show_" + IslandItem.SYSTEM, true)
                && preferences.getBoolean(key, defaultFor(key));
    }

    /**
     * Called when an ongoing notification leaves. A call that was answered becomes "Call ended" with
     * how long it lasted; a recording becomes "Recording stopped". Nothing else about the call or
     * the recording, not even the name, is shown or kept.
     */
    void ended(IslandItem item) {
        if (!watching || item == null || !item.hasClock() || item.countDown) return;
        boolean call = IslandItem.CALL.equals(item.kind);
        boolean recording = "recording".equals(item.kind);
        if (!call && !recording || !wanted(call ? CALL_ENDED : RECORDING_STOPPED)) return;
        // With the optional call state on, Android's own call state times the call instead.
        if (call && dev.island.Advanced.handlesCallEnded()) return;
        long length = android.os.SystemClock.elapsedRealtime() - item.clockBase;
        if (length < 1_000L || length > 24L * 3_600_000L) return;
        show(new IslandItem.Builder(call ? "system:call" : "system:recording", IslandItem.SYSTEM)
                .title(context.getString(call ? R.string.event_call_ended : R.string.event_recording_stopped))
                .subtitle(dev.island.Stopwatch.format(length))
                .accent(call ? RED : WHITE)
                .symbol(call ? IslandItem.SYMBOL_PHONE_DOWN : IslandItem.SYMBOL_CHECK)
                .build());
    }

    private void showBattery(String id, int title, int level, int accent) {
        if (level < 0) return;
        show(new IslandItem.Builder(id, IslandItem.SYSTEM)
                .title(context.getString(title))
                .subtitle(level + "%")
                .level(level)
                .accent(accent)
                .symbol(IslandItem.SYMBOL_BATTERY)
                .build());
    }

    private void show(IslandItem item) {
        current = item;
        main.removeCallbacks(clear);
        main.postDelayed(clear, SHOW);
        changed.run();
    }

    private static BatteryWatch.Reading read(Intent intent) {
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int percent = level < 0 || scale <= 0 ? -1 : Math.round(level * 100f / scale);
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
        int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        return new BatteryWatch.Reading(percent, status == BatteryManager.BATTERY_STATUS_FULL, plugged != 0,
                plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS);
    }

    /** True when the battery sticky broadcast says the phone charges wirelessly. */
    /**
     * What kind of charging the battery broadcast describes: wireless, a dock, a fast charger (18 W
     * or more, from the charger's own reported maximum current and voltage where the phone
     * reports them), a computer's USB port, or an ordinary charger. Returns the title to show.
     */
    static int chargingTitle(Context context) {
        Intent sticky = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (sticky == null) return R.string.charging;
        int plugged = sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        if (plugged == BatteryManager.BATTERY_PLUGGED_WIRELESS) return R.string.charging_wireless;
        if (Build.VERSION.SDK_INT >= 33 && plugged == BatteryManager.BATTERY_PLUGGED_DOCK) return R.string.charging_dock;
        return chargingKind(plugged == BatteryManager.BATTERY_PLUGGED_USB,
                sticky.getIntExtra("max_charging_current", -1), sticky.getIntExtra("max_charging_voltage", -1));
    }

    /** Pure decision for {@link #chargingTitle}, from microamps and microvolts. */
    static int chargingKind(boolean usb, int microamps, int microvolts) {
        double watts = microamps > 0 && microvolts > 0 ? microamps / 1e6 * (microvolts / 1e6) : -1;
        if (watts >= 18.0) return R.string.charging_fast;
        if (usb && watts >= 0 && watts < 7.5) return R.string.charging_usb;
        return R.string.charging;
    }

    static boolean wireless(Context context) {
        Intent sticky = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return sticky != null && sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                == BatteryManager.BATTERY_PLUGGED_WIRELESS;
    }
}
