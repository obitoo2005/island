package dev.island;

import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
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

    public static java.util.List<String> accessoryLevels() { return OptionalEvents.accessoryLevels(); }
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
        screen.toggle(screen.getString(R.string.rate), "look_network_rate", false);
        screen.note(screen.getString(R.string.rate_help));
        feature(screen, OptionalEvents.WIFI, R.string.optional_wifi, R.string.optional_wifi_help);
        feature(screen, OptionalEvents.BLUETOOTH, R.string.optional_bluetooth, R.string.optional_bluetooth_help);
        feature(screen, OptionalEvents.CALLS, R.string.optional_calls, R.string.optional_calls_help);
        feature(screen, dev.island.advanced.CallerDetails.CONTACTS, R.string.optional_contacts,
                R.string.optional_contacts_help);
        feature(screen, dev.island.advanced.CallerDetails.CALL_LOG, R.string.optional_call_log,
                R.string.optional_call_log_help);
        if (OptionalEvents.captureSupported()) {
            feature(screen, OptionalEvents.SCREEN_CAPTURE, R.string.optional_capture, R.string.optional_capture_help);
        }
        shizuku(screen);
        weatherSettings(screen);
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
        int state = connectionStatus(screen);
        screen.note(screen.getString(R.string.optional_unlock_help) + "\n" + screen.getString(state));
        if (ShizukuLink.state(screen) == ShizukuLink.State.NEEDS_PERMISSION) {
            screen.card.addView(screen.action(screen.getString(R.string.shizuku_ask), () -> {
                ShizukuLink.requestPermission();
                screen.recreate();
            }));
        }
        screen.card.addView(screen.action(screen.getString(R.string.shizuku_dashboard), () -> shizukuDashboard(screen)));
        screen.card.addView(screen.action(screen.getString(R.string.shizuku_guide), () -> new AlertDialog.Builder(screen)
                .setTitle(R.string.shizuku_guide)
                .setMessage(android.os.Build.VERSION.SDK_INT >= 30 ? R.string.shizuku_guide_wireless : R.string.shizuku_guide_adb)
                .setPositiveButton(android.R.string.ok, null).show()));
    }

    /** Everything Andronymic knows about its Shizuku link, read when opened. Nothing is changed here. */
    private static void shizukuDashboard(SettingsActivity screen) {
        ShizukuLink.State state = ShizukuLink.state(screen);
        int version = ShizukuLink.serverVersion();
        Boolean root = ShizukuLink.rootMode();
        StringBuilder text = new StringBuilder();
        text.append(screen.getString(R.string.shizuku_row_app,
                screen.getString(ShizukuLink.installed(screen) ? R.string.shizuku_yes : R.string.shizuku_no))).append('\n');
        text.append(screen.getString(R.string.shizuku_row_service, version < 0
                ? screen.getString(R.string.shizuku_stopped)
                : screen.getString(root == null ? R.string.shizuku_running : root
                        ? R.string.shizuku_running_root : R.string.shizuku_running_adb, version))).append('\n');
        text.append(screen.getString(R.string.shizuku_row_permission, screen.getString(
                ShizukuLink.permitted() ? R.string.shizuku_yes
                        : state == ShizukuLink.State.OFF ? R.string.shizuku_not_asked : R.string.shizuku_no))).append('\n');
        text.append(screen.getString(R.string.shizuku_row_feature, screen.getString(
                ShizukuLink.enabled(screen) ? R.string.shizuku_on : R.string.shizuku_off_short))).append('\n');
        text.append(screen.getString(R.string.shizuku_row_reading, screen.getString(
                ShizukuLink.readingNow() ? R.string.shizuku_yes : R.string.shizuku_no))).append('\n');
        long last = IslandConfig.prefs(screen).getLong(ShizukuLink.LAST_SIGNAL, 0);
        text.append(screen.getString(R.string.shizuku_row_last, last <= 0 ? screen.getString(R.string.shizuku_never)
                : android.text.format.DateUtils.getRelativeTimeSpanString(last, System.currentTimeMillis(),
                        android.text.format.DateUtils.MINUTE_IN_MILLIS))).append("\n\n");
        text.append(screen.getString(R.string.shizuku_scope)).append("\n\n");
        if (state == ShizukuLink.State.UNSUPPORTED) text.append(screen.getString(R.string.shizuku_unsupported)).append("\n");
        if (state == ShizukuLink.State.NEEDS_PERMISSION) text.append(screen.getString(R.string.shizuku_permission)).append("\n");
        text.append(screen.getString(R.string.public_signals)).append("\n");
        String[] keys = {OptionalEvents.WIFI, OptionalEvents.BLUETOOTH, OptionalEvents.SCREEN_CAPTURE};
        int[] names = {R.string.optional_wifi, R.string.optional_bluetooth, R.string.optional_capture};
        for (int i = 0; i < keys.length; i++) {
            int status = keys[i].equals(OptionalEvents.SCREEN_CAPTURE) && !OptionalEvents.captureSupported()
                    ? R.string.capture_requires_35 : OptionalEvents.ready(screen, keys[i]) ? R.string.shizuku_on
                    : IslandConfig.prefs(screen).getBoolean(keys[i], false) ? R.string.optional_not_allowed
                    : R.string.shizuku_off_short;
            text.append(screen.getString(names[i])).append(" · ").append(screen.getString(status)).append('\n');
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(screen).setTitle(R.string.shizuku_dashboard)
                .setMessage(text).setPositiveButton(android.R.string.ok, null);
        Intent open = screen.getPackageManager().getLaunchIntentForPackage("moe.shizuku.privileged.api");
        if (open != null) dialog.setNeutralButton(R.string.shizuku_open, (d, w) -> {
            try {
                screen.startActivity(open);
            } catch (RuntimeException unavailable) {
                // Shizuku was removed while the dialog was open.
            }
        });
        dialog.show();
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
        if (locating) {
            locating = false;
            locateOnce(screen);
        }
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

    // Online lyrics (LRCLIB). Off by default; sends only a song's title and artist.

    private static final int IMPORT_LYRICS = 4207;
    private static String[] importFor;

    public static boolean onlineLyricsOn(android.content.SharedPreferences prefs) {
        return dev.island.advanced.OnlineLyrics.on(prefs);
    }

    /** Lyrics found online for this track, or null. Called on the lyrics worker thread. */
    public static dev.island.events.Lyrics onlineLyrics(Context context, String title, String artist, long durationMs) {
        return dev.island.advanced.OnlineLyrics.find(context, title, artist, durationMs);
    }

    static void lyricsSettings(SettingsActivity screen) {
        android.content.SharedPreferences prefs = IslandConfig.prefs(screen);
        Switch online = screen.toggle(screen.getString(R.string.lyrics_online), dev.island.advanced.OnlineLyrics.ENABLED, false);
        online.setOnCheckedChangeListener((button, on) -> {
            if (!on) {
                prefs.edit().putBoolean(dev.island.advanced.OnlineLyrics.ENABLED, false).apply();
                dev.island.events.LyricsStore.forget();
                return;
            }
            // Say exactly what is sent, and to whom, before anything is.
            new AlertDialog.Builder(screen)
                    .setTitle(R.string.lyrics_online)
                    .setMessage(R.string.lyrics_online_consent)
                    .setPositiveButton(R.string.optional_unlock_allow, (dialog, which) -> {
                        prefs.edit().putBoolean(dev.island.advanced.OnlineLyrics.ENABLED, true).apply();
                        dev.island.events.LyricsStore.forget();
                        screen.recreate();
                    })
                    .setNegativeButton(android.R.string.cancel, (dialog, which) -> button.setChecked(false))
                    .setOnCancelListener(dialog -> button.setChecked(false))
                    .show();
        });
        screen.note(screen.getString(R.string.lyrics_online_help));
        if (!onlineLyricsOn(prefs)) return;
        screen.toggle(screen.getString(R.string.lyrics_online_plain), dev.island.advanced.OnlineLyrics.PLAIN, true);
        screen.note(screen.getString(R.string.lyrics_online_plain_help));
        screen.toggle(screen.getString(R.string.lyrics_online_keep), dev.island.advanced.OnlineLyrics.KEEP, true);
        screen.card.addView(screen.action(screen.getString(R.string.lyrics_online_search), () -> searchLyrics(screen)));
        screen.card.addView(screen.action(screen.getString(R.string.lyrics_online_import), () -> importLyrics(screen)));
        int saved = dev.island.advanced.OnlineLyrics.saved(screen);
        screen.card.addView(screen.action(screen.getResources().getQuantityString(R.plurals.lyrics_online_clear, saved, saved), () -> {
            dev.island.advanced.OnlineLyrics.clear(screen);
            dev.island.events.LyricsStore.forget();
            screen.recreate();
        }));
    }

    /** Two fields for the song, filled in with the one that played last. */
    private static void songFields(SettingsActivity screen, String okLabel, java.util.function.BiConsumer<String, String> done) {
        String[] last = dev.island.events.LyricsStore.lastTrack();
        android.widget.LinearLayout fields = new android.widget.LinearLayout(screen);
        fields.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = Math.round(20 * screen.getResources().getDisplayMetrics().density);
        fields.setPadding(pad, pad / 2, pad, 0);
        android.widget.EditText title = new android.widget.EditText(screen);
        title.setHint(R.string.lyrics_online_song);
        title.setSingleLine(true);
        android.widget.EditText artist = new android.widget.EditText(screen);
        artist.setHint(R.string.lyrics_online_artist);
        artist.setSingleLine(true);
        if (last != null) {
            title.setText(last[0]);
            artist.setText(last[1]);
        }
        fields.addView(title);
        fields.addView(artist);
        new AlertDialog.Builder(screen)
                .setTitle(okLabel)
                .setView(fields)
                .setPositiveButton(okLabel, (dialog, which) -> {
                    String t = title.getText().toString().trim();
                    if (!t.isEmpty()) done.accept(t, artist.getText().toString().trim());
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void searchLyrics(SettingsActivity screen) {
        songFields(screen, screen.getString(R.string.lyrics_online_search), (title, artist) -> new Thread(() -> {
            java.util.List<dev.island.advanced.OnlineLyrics.Result> results;
            try {
                results = dev.island.advanced.OnlineLyrics.search(null, null, (title + " " + artist).trim());
            } catch (Exception offline) {
                results = null;
            }
            java.util.List<dev.island.advanced.OnlineLyrics.Result> found = results;
            screen.runOnUiThread(() -> showResults(screen, title, artist, found));
        }, "andronymic-lyrics-search").start());
    }

    private static void showResults(SettingsActivity screen, String title, String artist,
                                    java.util.List<dev.island.advanced.OnlineLyrics.Result> results) {
        if (screen.isFinishing() || screen.isDestroyed()) return;
        if (results == null || results.isEmpty()) {
            android.widget.Toast.makeText(screen, results == null ? R.string.lyrics_online_offline
                    : R.string.lyrics_online_none, android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        String[] rows = new String[results.size()];
        for (int i = 0; i < rows.length; i++) {
            dev.island.advanced.OnlineLyrics.Result r = results.get(i);
            long seconds = Math.round(r.seconds);
            rows[i] = screen.getString(R.string.lyrics_online_row, r.artist, r.track, seconds / 60, seconds % 60,
                    screen.getString(r.instrumental ? R.string.lyrics_online_kind_instrumental
                            : r.timed() ? R.string.lyrics_online_kind_timed : R.string.lyrics_online_kind_plain));
        }
        new AlertDialog.Builder(screen)
                .setTitle(R.string.lyrics_online_pick)
                .setItems(rows, (dialog, which) -> {
                    dev.island.advanced.OnlineLyrics.choose(screen, title, artist, results.get(which));
                    dev.island.events.LyricsStore.forget();
                    android.widget.Toast.makeText(screen, R.string.lyrics_online_chosen, android.widget.Toast.LENGTH_SHORT).show();
                    screen.recreate();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void importLyrics(SettingsActivity screen) {
        songFields(screen, screen.getString(R.string.lyrics_online_import), (title, artist) -> {
            importFor = new String[] {title, artist};
            android.content.Intent pick = new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(android.content.Intent.CATEGORY_OPENABLE)
                    .setType("*/*");
            try {
                screen.startActivityForResult(pick, IMPORT_LYRICS);
            } catch (RuntimeException unavailable) {
                android.widget.Toast.makeText(screen, R.string.lyrics_unavailable, android.widget.Toast.LENGTH_LONG).show();
            }
        });
    }

    /** Handles a picked LRC file. Returns false for any other request. */
    static boolean activityResult(SettingsActivity screen, int request, int result, android.content.Intent data) {
        if (request != IMPORT_LYRICS) return false;
        String[] song = importFor;
        importFor = null;
        if (result != android.app.Activity.RESULT_OK || data == null || data.getData() == null || song == null) return true;
        boolean ok = false;
        try (java.io.InputStream in = screen.getContentResolver().openInputStream(data.getData())) {
            if (in != null) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) > 0 && out.size() <= dev.island.events.Lyrics.MAX_BYTES) out.write(buffer, 0, read);
                if (out.size() <= dev.island.events.Lyrics.MAX_BYTES) {
                    ok = dev.island.advanced.OnlineLyrics.importFile(screen, song[0], song[1],
                            out.toString(java.nio.charset.StandardCharsets.UTF_8.name()));
                }
            }
        } catch (java.io.IOException | RuntimeException unreadable) {
            ok = false;
        }
        dev.island.events.LyricsStore.forget();
        android.widget.Toast.makeText(screen, ok ? R.string.lyrics_online_imported : R.string.lyrics_online_import_failed,
                android.widget.Toast.LENGTH_LONG).show();
        screen.recreate();
        return true;
    }

    // Weather on the at-a-glance card (Open-Meteo). Off by default.

    private static boolean locating;

    public static String weather(Context context) {
        return dev.island.advanced.Weather.line(context);
    }

    private static void weatherSettings(SettingsActivity screen) {
        android.content.SharedPreferences prefs = IslandConfig.prefs(screen);
        Switch toggle = screen.toggle(screen.getString(R.string.weather), dev.island.advanced.Weather.ENABLED, false);
        toggle.setOnCheckedChangeListener((button, on) -> {
            if (!on) {
                prefs.edit().putBoolean(dev.island.advanced.Weather.ENABLED, false).apply();
                screen.recreate();
                return;
            }
            new AlertDialog.Builder(screen)
                    .setTitle(R.string.weather)
                    .setMessage(R.string.weather_consent)
                    .setPositiveButton(R.string.optional_unlock_allow, (dialog, which) -> {
                        prefs.edit().putBoolean(dev.island.advanced.Weather.ENABLED, true).apply();
                        screen.recreate();
                    })
                    .setNegativeButton(android.R.string.cancel, (dialog, which) -> button.setChecked(false))
                    .setOnCancelListener(dialog -> button.setChecked(false))
                    .show();
        });
        String place = dev.island.advanced.Weather.placeName(prefs);
        screen.note(screen.getString(R.string.weather_help) + "\n" + (place == null
                ? screen.getString(R.string.weather_no_place) : screen.getString(R.string.weather_place_now, place)));
        if (!dev.island.advanced.Weather.on(prefs)) return;
        screen.toggle(screen.getString(R.string.weather_fahrenheit), dev.island.advanced.Weather.FAHRENHEIT, false);
        screen.card.addView(screen.action(screen.getString(R.string.weather_choose), () -> chooseCity(screen)));
        screen.card.addView(screen.action(screen.getString(R.string.weather_locate), () -> {
            if (screen.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                locateOnce(screen);
            } else {
                locating = true;
                screen.requestPermissions(new String[] {android.Manifest.permission.ACCESS_COARSE_LOCATION}, PERMISSION_REQUEST);
            }
        }));
        if (place != null) {
            screen.card.addView(screen.action(screen.getString(R.string.weather_forget), () -> {
                dev.island.advanced.Weather.forget(screen);
                screen.recreate();
            }));
        }
    }

    private static void locateOnce(SettingsActivity screen) {
        dev.island.advanced.Weather.locateOnce(screen, found -> screen.runOnUiThread(() -> {
            android.widget.Toast.makeText(screen, found ? R.string.weather_located : R.string.weather_not_located,
                    android.widget.Toast.LENGTH_LONG).show();
            if (found && !screen.isFinishing() && !screen.isDestroyed()) screen.recreate();
        }));
    }

    private static void chooseCity(SettingsActivity screen) {
        android.widget.EditText name = new android.widget.EditText(screen);
        name.setHint(R.string.weather_city);
        name.setSingleLine(true);
        android.widget.FrameLayout frame = new android.widget.FrameLayout(screen);
        int pad = Math.round(20 * screen.getResources().getDisplayMetrics().density);
        frame.setPadding(pad, pad / 2, pad, 0);
        frame.addView(name);
        new AlertDialog.Builder(screen)
                .setTitle(R.string.weather_choose)
                .setView(frame)
                .setPositiveButton(R.string.weather_search, (dialog, which) -> {
                    String query = name.getText().toString().trim();
                    if (query.length() < 2) return;
                    new Thread(() -> {
                        java.util.List<dev.island.advanced.Weather.Place> places;
                        try {
                            places = dev.island.advanced.Weather.search(query);
                        } catch (Exception offline) {
                            places = null;
                        }
                        java.util.List<dev.island.advanced.Weather.Place> found = places;
                        screen.runOnUiThread(() -> showPlaces(screen, found));
                    }, "andronymic-weather-search").start();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void showPlaces(SettingsActivity screen, java.util.List<dev.island.advanced.Weather.Place> places) {
        if (screen.isFinishing() || screen.isDestroyed()) return;
        if (places == null || places.isEmpty()) {
            android.widget.Toast.makeText(screen, places == null ? R.string.weather_offline : R.string.weather_no_match,
                    android.widget.Toast.LENGTH_LONG).show();
            return;
        }
        String[] rows = new String[places.size()];
        for (int i = 0; i < rows.length; i++) {
            dev.island.advanced.Weather.Place p = places.get(i);
            rows[i] = p.area.isEmpty() ? p.name : p.name + ", " + p.area;
        }
        new AlertDialog.Builder(screen)
                .setTitle(R.string.weather_choose)
                .setItems(rows, (dialog, which) -> {
                    dev.island.advanced.Weather.Place p = places.get(which);
                    dev.island.advanced.Weather.choose(screen, p.name, p.latitude, p.longitude);
                    screen.recreate();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    static int connectionStatus(Context screen) {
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
        return state;
    }
}
