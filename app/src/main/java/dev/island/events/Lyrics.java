package dev.island.events;

import android.util.LruCache;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import dev.island.ui.LyricLines;

/**
 * Looks up time-synced lyrics on LRCLIB, a free public lyrics database, one request per track.
 * Only the track's title, artist, album and length are sent.
 */
final class Lyrics {
    private final LruCache<String, Found> cache = new LruCache<>(24);
    private final Set<String> pending = new HashSet<>();
    private final Runnable changed;

    private static final class Found {
        final LyricLines lines;

        Found(LyricLines lines) {
            this.lines = lines;
        }
    }

    Lyrics(Runnable changed) {
        this.changed = changed;
    }

    /** Lyrics for a track if already known; otherwise starts a lookup and returns null. */
    LyricLines lookup(String title, String artist, String album, long durationMs) {
        if (title == null || title.isEmpty() || artist == null || artist.isEmpty()) {
            return null;
        }
        String key = (title + "\n" + artist).toLowerCase(Locale.ROOT);
        Found found = cache.get(key);
        if (found != null) {
            return found.lines;
        }
        if (pending.add(key)) {
            Net.run(() -> {
                LyricLines lines = fetch(title, artist, album, durationMs);
                Net.post(() -> {
                    pending.remove(key);
                    cache.put(key, new Found(lines));
                    if (lines != null) {
                        changed.run();
                    }
                });
            });
        }
        return null;
    }

    private static LyricLines fetch(String title, String artist, String album, long durationMs) {
        StringBuilder exact = new StringBuilder("https://lrclib.net/api/get?track_name=")
                .append(Net.encode(title)).append("&artist_name=").append(Net.encode(artist));
        if (album != null && !album.isEmpty()) {
            exact.append("&album_name=").append(Net.encode(album));
        }
        if (durationMs > 0) {
            exact.append("&duration=").append(Math.round(durationMs / 1000.0));
        }
        LyricLines lines = synced(Net.read(exact.toString()));
        if (lines != null) {
            return lines;
        }
        String body = Net.read("https://lrclib.net/api/search?track_name=" + Net.encode(title)
                + "&artist_name=" + Net.encode(artist));
        if (body == null) {
            return null;
        }
        try {
            JSONArray results = new JSONArray(body);
            LyricLines best = null;
            long bestGap = Long.MAX_VALUE;
            for (int i = 0; i < Math.min(results.length(), 10); i++) {
                JSONObject result = results.getJSONObject(i);
                LyricLines candidate = LyricLines.parse(result.optString("syncedLyrics", ""));
                if (candidate == null) {
                    continue;
                }
                long gap = durationMs <= 0 ? 0
                        : Math.abs(Math.round(result.optDouble("duration", 0) * 1000) - durationMs);
                if (gap < bestGap) {
                    best = candidate;
                    bestGap = gap;
                }
            }
            // A version more than ten seconds longer or shorter would drift out of time.
            return bestGap <= 10_000L ? best : null;
        } catch (JSONException malformed) {
            return null;
        }
    }

    private static LyricLines synced(String body) {
        if (body == null) {
            return null;
        }
        try {
            JSONObject result = new JSONObject(body);
            return result.optBoolean("instrumental") ? null
                    : LyricLines.parse(result.optString("syncedLyrics", ""));
        } catch (JSONException malformed) {
            return null;
        }
    }
}
