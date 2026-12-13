package dev.island.events;

import java.util.Locale;
import java.util.regex.Pattern;

/** Only expose recognizable actions the active session actually advertises. */
final class MediaOptions {
    private static final long[] LINGER_SECONDS = {0, 30, 60, 180, 300, 900, 1800};
    private static final Pattern SEPARATOR = Pattern.compile("[^a-z]+");
    private static final Pattern FAVORITE = Pattern.compile(
            "\\b(?:like|unlike|favorite|favourite|unfavorite|unfavourite|heart|unheart|thumbs up|save track)\\b");

    static long lingerMillis(int setting) {
        int i = setting >= 0 && setting < LINGER_SECONDS.length ? setting : 3;
        return LINGER_SECONDS[i] * 1000;
    }

    static String type(String id, String label) {
        String value = SEPARATOR.matcher((id + " " + label).toLowerCase(Locale.ROOT)).replaceAll(" ");
        if (value.contains("dislike") || value.contains("thumbs down") || value.contains("playlist")) return "";
        if (value.contains("shuffle")) return "shuffle";
        if (value.contains("repeat")) return "repeat";
        return FAVORITE.matcher(value).find() ? "favorite" : "";
    }

    private MediaOptions() {}
}
