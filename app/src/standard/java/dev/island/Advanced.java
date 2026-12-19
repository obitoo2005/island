package dev.island;

import android.content.Context;

import dev.island.ui.IslandItem;

/**
 * The Standard build has no optional permissions and no Shizuku. Every hook here does nothing,
 * so the Standard app keeps exactly the two permissions it asks for at setup.
 */
public final class Advanced {
    /** False in the Standard build. */
    public static final boolean BUILD = false;

    static int connectionStatus(Context screen) { return 0; }

    private Advanced() {}

    static void attach(Context context) {}

    static void detach() {}

    static void screenOn(Context context) {}

    static void screenOff() {}

    static void userPresent() {}

    public static void watch(boolean on, Runnable changed) {}

    public static java.util.List<String> accessoryLevels() { return java.util.Collections.emptyList(); }
    public static IslandItem current() {
        return null;
    }

    public static boolean handlesCallEnded() {
        return false;
    }

    /** The Standard build never reads contacts. */
    public static dev.island.events.CallerInfo caller(Context context, String personUri, String title) {
        return null;
    }

    static void settings(SettingsActivity screen) {
        screen.section(screen.getString(R.string.optional_section));
        screen.note(screen.getString(R.string.optional_standard));
    }

    static void permissionResult(SettingsActivity screen) {}

    /** The Standard build has no exact alarm access; timers are best effort. */
    public static boolean exactTimers(Context context) {
        return false;
    }

    static void timerSettings(SettingsActivity screen) {}

    /** The Standard build never goes online, so lyrics come from the local folder only. */
    public static boolean onlineLyricsOn(android.content.SharedPreferences prefs) {
        return false;
    }

    public static dev.island.events.Lyrics onlineLyrics(Context context, String title, String artist, long durationMs) {
        return null;
    }

    static void lyricsSettings(SettingsActivity screen) {}

    static boolean activityResult(SettingsActivity screen, int request, int result, android.content.Intent data) {
        return false;
    }

    /** The Standard build has no weather, which would need the network. */
    public static String weather(Context context) {
        return null;
    }
}
