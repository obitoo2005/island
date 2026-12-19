package dev.island.events;

import android.graphics.Bitmap;

/**
 * Who is on a call, as the Advanced build's optional contact lookup found it. Kept in memory only,
 * for the call card, and never logged, saved or sent anywhere.
 */
public final class CallerInfo {
    /** The contact's name, or null when the number is not a saved contact. */
    public final String name;
    /** The contact's own photo, or null. */
    public final Bitmap photo;

    public CallerInfo(String name, Bitmap photo) {
        this.name = name;
        this.photo = photo;
    }

    /** True when a call card's title is a bare phone number rather than a name. */
    public static boolean looksLikeNumber(String title) {
        if (title == null) return false;
        int digits = 0;
        for (int i = 0; i < title.length(); i++) {
            char c = title.charAt(i);
            if (Character.isDigit(c)) digits++;
            else if ("+-() .#*\u202a\u202c\u200e".indexOf(c) < 0) return false;
        }
        return digits >= 3;
    }
}
