package dev.island;

import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.widget.Switch;

import dev.island.advanced.OptionalEvents;
import dev.island.advanced.ShizukuLink;
import dev.island.ui.IslandItem;

/**
 * Optional features of the Advanced build. Nothing here runs, and no permission is asked for,
 * until the person turns a feature on in settings. Each feature says what it reads and why
 * before it asks. Turning one off stops it at once.
 */
public final class Advanced {
    /** True in the Advanced build. */
    public static final boolean BUILD = true;
    private static final int PERMISSION_REQUEST = 4206;

    private Advanced() {}

    static void attach(Context context) {
        OptionalEvents.attach(context);
        ShizukuLink.attach(context, null);
    }

    static void detach() {
        ShizukuLink.detach();
        OptionalEvents.detach();
    }

    static void screenOn(Context context) {
        KeyguardManager keyguard = context.getSystemService(KeyguardManager.class);
        if (keyguard != null && keyguard.isKeyguardLocked()) ShizukuLink.lockScreenShown();
    }

    static void screenOff() {
        ShizukuLink.stopReading();
    }

    static void userPresent() {
        ShizukuLink.unlocked();
    }

    public static void watch(boolean on, Runnable changed) {
        OptionalEvents.watch(on, changed);
    }

    public static IslandItem current() {
        return OptionalEvents.current();
    }

    public static boolean handlesCallEnded() {
        return OptionalEvents.handlesCallEnded();
    }

    /** A caller's contact name and photo, when contact lookup is on and allowed. */
    public static dev.island.events.CallerInfo caller(Context context, String personUri, String title) {
        return dev.island.advanced.CallerDetails.lookup(context, personUri, title);
    }

    /** The optional features and their permissions, each with its purpose and its state. */
    static void settings(SettingsActivity screen) {
        screen.section(screen.getString(R.string.optional_section));
        screen.note(screen.getString(R.string.optional_advanced));
        feature(screen, OptionalEvents.WIFI, R.string.optional_wifi, R.string.optional_wifi_help);
        feature(screen, OptionalEvents.BLUETOOTH, R.string.optional_bluetooth, R.string.optional_bluetooth_help);
        feature(screen, OptionalEvents.CALLS, R.string.optional_calls, R.string.optional_calls_help);
        feature(screen, dev.island.advanced.CallerDetails.CONTACTS, R.string.optional_contacts,
                R.string.optional_contacts_help);
        feature(screen, dev.island.advanced.CallerDetails.CALL_LOG, R.string.optional_call_log,
                R.string.optional_call_log_help);
        shizuku(screen);
        screen.card.addView(screen.action(screen.getString(R.string.optional_check), screen::recreate));
    }

    private static void feature(SettingsActivity screen, String key, int title, int help) {
        Switch toggle = screen.toggle(screen.getString(title), key, false);
        String permission = OptionalEvents.permissionFor(key);
        toggle.setOnCheckedChangeListener((button, on) -> {
            IslandConfig.prefs(screen).edit().putBoolean(key, on).apply();
            if (on && permission != null && !OptionalEvents.granted(screen, permission)) {
                screen.requestPermissions(new String[] {permission}, PERMISSION_REQUEST);
            }
            OptionalEvents.refresh(screen);
        });
        screen.note(screen.getString(help) + "\n" + screen.getString(permission == null ? R.string.optional_no_prompt
                : OptionalEvents.granted(screen, permission) ? R.string.optional_allowed : R.string.optional_not_allowed));
    }

    private static void shizuku(SettingsActivity screen) {
        Switch toggle = screen.toggle(screen.getString(R.string.optional_unlock), dev.island.ui.UnlockMethod.KEY, false);
        toggle.setOnCheckedChangeListener((button, on) -> {
            if (!on) {
                ShizukuLink.setEnabled(screen, false);
                screen.recreate();
                return;
            }
            // Say exactly what is read before Shizuku is asked for anything.
            new AlertDialog.Builder(screen)
                    .setTitle(R.string.optional_unlock)
                    .setMessage(R.string.optional_unlock_consent)
                    .setPositiveButton(R.string.optional_unlock_allow, (dialog, which) -> {
                        ShizukuLink.setEnabled(screen, true);
                        ShizukuLink.attach(screen, null);
                        ShizukuLink.requestPermission();
                        screen.recreate();
                    })
                    .setNegativeButton(android.R.string.cancel, (dialog, which) -> toggle.setChecked(false))
                    .setOnCancelListener(dialog -> toggle.setChecked(false))
                    .show();
        });
        int state;
        switch (ShizukuLink.state(screen)) {
            case OFF: state = R.string.shizuku_off; break;
            case NOT_RUNNING:
                state = ShizukuLink.installed(screen) ? R.string.shizuku_not_running : R.string.shizuku_not_installed;
                break;
            case TOO_OLD: state = R.string.shizuku_too_old; break;
            case NEEDS_PERMISSION: state = R.string.shizuku_permission; break;
            case CONNECTING: state = R.string.shizuku_connecting; break;
            case UNSUPPORTED: state = R.string.shizuku_unsupported; break;
            default:
                state = IslandConfig.prefs(screen).getBoolean(ShizukuLink.SEEN, false)
                        ? R.string.shizuku_working : R.string.shizuku_waiting;
                break;
        }
        screen.note(screen.getString(R.string.optional_unlock_help) + "\n" + screen.getString(state));
        if (ShizukuLink.state(screen) == ShizukuLink.State.NEEDS_PERMISSION) {
            screen.card.addView(screen.action(screen.getString(R.string.shizuku_ask), () -> {
                ShizukuLink.requestPermission();
                screen.recreate();
            }));
        }
    }

    /** Exact timer alarms: on when the person turned them on and Android allows them. */
    public static final String EXACT_TIMERS = "timer_exact";

    public static boolean exactTimers(Context context) {
        if (!IslandConfig.prefs(context).getBoolean(EXACT_TIMERS, false)) return false;
        if (android.os.Build.VERSION.SDK_INT < 31) return true;
        android.app.AlarmManager alarms = context.getSystemService(android.app.AlarmManager.class);
        return alarms != null && alarms.canScheduleExactAlarms();
    }

    /** The exact alarm switch, with Android's own page for the access from Android 12. */
    static void timerSettings(SettingsActivity screen) {
        Switch toggle = screen.toggle(screen.getString(R.string.optional_exact_timers), EXACT_TIMERS, false);
        boolean needsAccess = android.os.Build.VERSION.SDK_INT >= 31;
        android.app.AlarmManager alarms = screen.getSystemService(android.app.AlarmManager.class);
        boolean allowed = android.os.Build.VERSION.SDK_INT < 31 || alarms != null && alarms.canScheduleExactAlarms();
        toggle.setOnCheckedChangeListener((button, on) -> {
            IslandConfig.prefs(screen).edit().putBoolean(EXACT_TIMERS, on).apply();
            if (on && !allowed) openExactAlarmAccess(screen);
            Tools.rescheduleTimers(screen);
            screen.recreate();
        });
        screen.note(screen.getString(R.string.optional_exact_timers_help) + "\n" + screen.getString(
                !needsAccess ? R.string.optional_no_prompt
                        : allowed ? R.string.optional_allowed : R.string.optional_exact_not_allowed));
        if (needsAccess && !allowed && IslandConfig.prefs(screen).getBoolean(EXACT_TIMERS, false)) {
            screen.card.addView(screen.action(screen.getString(R.string.optional_exact_open),
                    () -> openExactAlarmAccess(screen)));
        }
    }

    private static void openExactAlarmAccess(SettingsActivity screen) {
        if (android.os.Build.VERSION.SDK_INT < 31) return;
        try {
            screen.startActivity(new android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                    android.net.Uri.parse("package:" + screen.getPackageName())));
        } catch (RuntimeException unavailable) {
            android.widget.Toast.makeText(screen, R.string.optional_exact_unavailable,
                    android.widget.Toast.LENGTH_LONG).show();
        }
    }

    /** A denied permission turns its feature back off, so nothing waits on it. */
    static void permissionResult(SettingsActivity screen) {
        for (String key : new String[] {OptionalEvents.BLUETOOTH, OptionalEvents.CALLS,
                dev.island.advanced.CallerDetails.CONTACTS, dev.island.advanced.CallerDetails.CALL_LOG}) {
            String permission = OptionalEvents.permissionFor(key);
            if (permission != null && !OptionalEvents.granted(screen, permission)) {
                IslandConfig.prefs(screen).edit().putBoolean(key, false).apply();
            }
        }
        dev.island.advanced.CallerDetails.forget();
        OptionalEvents.refresh(screen);
    }
}
