package dev.island;

import android.content.Context;
import android.provider.Settings;

/**
 * Keeps one island on screen when both builds are installed and turned on. The Advanced build
 * does everything the Standard one does, so the Standard build steps aside while the Advanced
 * build's accessibility service is on, and comes back as soon as it is turned off. Only
 * Android's list of enabled accessibility services is read; it needs no permission and says
 * nothing about other apps beyond which services are on.
 */
public final class Editions {
    private static volatile Boolean yielding;

    private Editions() {}

    /** True in the Standard build while the Advanced build's island is on. */
    public static boolean yielding(Context context) {
        if (Advanced.BUILD) return false;
        Boolean known = yielding;
        if (known != null) return known;
        boolean now;
        try {
            now = EditionNames.listed(Settings.Secure.getString(context.getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), EditionNames.siblingService(context.getPackageName()));
        } catch (RuntimeException unreadable) {
            now = false;
        }
        yielding = now;
        return now;
    }

    /** Forgets the cached answer after Android's list of enabled services changes. */
    public static void invalidate() {
        yielding = null;
    }
}
