package dev.island.advanced;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.island.IslandConfig;
import dev.island.R;
import dev.island.events.Lyrics;

/**
 * Optional online lyrics from LRCLIB, a free community lyrics database. Off by default. When on,
 * and only when no local lyrics file matches, it sends the playing song's title and artist and
 * nothing else. Found lyrics may be kept on the phone, in the app's private storage, until the
 * person clears them.
 */
public final class OnlineLyrics {
    public static final String ENABLED = "lyrics_online";
    /** Use plain lyrics, spread across the song, when no timed ones exist. */
    public static final String PLAIN = "lyrics_online_plain";
    /** Keep found lyrics on the phone so a song is looked up once. */
    public static final String KEEP = "lyrics_online_keep";
    static final String HOST = "lrclib.net";
    private static final String FOLDER = "lyrics-online";
    private static final int MAX_FILES = 300;
    /** How long a song with no lyrics online is left alone before asking again. */
    private static final long RETRY_MS = 30 * 60_000L;
    private static final Map<String, Long> missing = new LinkedHashMap<>(16, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
            return size() > 64;
        }
    };

    private OnlineLyrics() {}

    public static boolean on(SharedPreferences prefs) {
        return prefs.getBoolean(ENABLED, false);
    }

    /** One result from LRCLIB, as the person sees it in a manual search. */
    public static final class Result {
        public final long id;
        public final String track, artist, album;
        public final double seconds;
        public final boolean instrumental;
        final String synced, plain;

        Result(JSONObject json) {
            id = json.optLong("id", -1);
            track = text(json, "trackName");
            artist = text(json, "artistName");
            album = text(json, "albumName");
            seconds = json.optDouble("duration", 0);
            instrumental = json.optBoolean("instrumental", false);
            synced = text(json, "syncedLyrics");
            plain = text(json, "plainLyrics");
        }

        public boolean timed() {
            return !synced.isEmpty();
        }

        JSONObject saved() throws JSONException {
            return new JSONObject().put("id", id).put("trackName", track).put("artistName", artist)
                    .put("albumName", album).put("duration", seconds).put("instrumental", instrumental)
                    .put("syncedLyrics", synced).put("plainLyrics", plain);
        }
    }

    private static String text(JSONObject json, String name) {
        return json.isNull(name) ? "" : json.optString(name, "");
    }

    /** The cache key for a track: its artist and title, reduced to letters and digits. */
    static String key(String title, String artist) {
        return Lyrics.key(artist) + "\n" + Lyrics.key(title);
    }

    /** Lyrics for the playing track, or null. Runs on the lyrics worker thread, never the main one. */
    private static volatile int generation;

    public static Lyrics find(Context context, String title, String artist, long durationMs) {
        int started = generation;
        SharedPreferences prefs = IslandConfig.prefs(context);
        if (!on(prefs) || title == null || Lyrics.key(title).isEmpty()) return null;
        String key = key(title, artist);
        Result result = load(context, key);
        if (result == null) {
            synchronized (missing) {
                Long when = missing.get(key);
                if (when != null && SystemClock.elapsedRealtime() - when < RETRY_MS) return null;
            }
            try {
                result = best(search(title, artist, null), title, artist, durationMs);
            } catch (IOException | JSONException offline) {
                // No network or an unexpected reply: try again later, never crash.
                result = null;
            }
            if (result == null) {
                synchronized (missing) {
                    missing.put(key, SystemClock.elapsedRealtime());
                }
                return null;
            }
            synchronized (OnlineLyrics.class) {
                if (started != generation || !on(prefs)) return null;
                if (prefs.getBoolean(KEEP, true)) save(context, key, result);
            }
        }
        return lyrics(context, result, durationMs, prefs.getBoolean(PLAIN, true));
    }

    static Lyrics lyrics(Context context, Result result, long durationMs, boolean plain) {
        if (result.instrumental) return Lyrics.instrumental(context.getString(R.string.lyrics_online_instrumental));
        Lyrics synced = Lyrics.parse(result.synced);
        if (synced != null) return synced;
        return plain ? Lyrics.plain(result.plain, durationMs) : null;
    }

    /**
     * Searches LRCLIB by title and artist, or by free text when query is given. Sends only those
     * words. Must not run on the main thread.
     */
    public static List<Result> search(String title, String artist, String query) throws IOException, JSONException {
        Map<String, String> params = new LinkedHashMap<>();
        if (query != null) {
            params.put("q", query);
        } else {
            params.put("track_name", title);
            if (artist != null && !artist.isEmpty()) params.put("artist_name", artist);
        }
        Https.Reply reply = Https.get(HOST, "/api/search", params);
        List<Result> results = new ArrayList<>();
        if (reply.status != 200) return results;
        JSONArray array = new JSONArray(reply.body);
        for (int i = 0; i < array.length() && results.size() < 20; i++) {
            JSONObject item = array.optJSONObject(i);
            if (item != null) results.add(new Result(item));
        }
        return results;
    }

    /**
     * The result that fits this track: the same title and artist, a length within three seconds
     * when the length is known, and timed lyrics over plain ones.
     */
    static Result best(List<Result> results, String title, String artist, long durationMs) {
        Result chosen = null;
        int chosenScore = -1;
        for (Result result : results) {
            int score = Lyrics.fit(title, artist, durationMs, result.track, result.artist, result.seconds,
                    result.instrumental, result.timed(), !result.plain.isEmpty());
            if (score > chosenScore) {
                chosen = result;
                chosenScore = score;
            }
        }
        return chosen;
    }

    /** Uses this result for a track the person searched for by hand, replacing any earlier choice. */
    public static void choose(Context context, String title, String artist, Result result) {
        save(context, key(title, artist), result);
        synchronized (missing) {
            missing.remove(key(title, artist));
        }
    }

    /** Uses an LRC file the person picked for this track. Returns false when it holds no timed line. */
    public static boolean importFile(Context context, String title, String artist, String text) {
        if (Lyrics.parse(text) == null) return false;
        try {
            JSONObject json = new JSONObject().put("id", -1).put("trackName", title).put("artistName", artist)
                    .put("syncedLyrics", text);
            save(context, key(title, artist), new Result(json));
            synchronized (missing) {
                missing.remove(key(title, artist));
            }
            return true;
        } catch (JSONException impossible) {
            return false;
        }
    }

    /** How many songs' lyrics are kept on the phone. */
    public static int saved(Context context) {
        File[] files = folder(context).listFiles();
        return files == null ? 0 : files.length;
    }

    /** Deletes every kept lyric and forgets which songs had none. */
    public static synchronized void clear(Context context) {
        generation++;
        File[] files = folder(context).listFiles();
        if (files != null) for (File file : files) file.delete();
        synchronized (missing) {
            missing.clear();
        }
    }

    private static File folder(Context context) {
        return new File(context.getFilesDir(), FOLDER);
    }

    private static File file(Context context, String key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder();
            for (int i = 0; i < 16; i++) name.append(String.format("%02x", digest[i]));
            return new File(folder(context), name + ".json");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static Result load(Context context, String key) {
        File file = file(context, key);
        if (!file.isFile() || file.length() > 512 * 1024) return null;
        try (InputStream in = new FileInputStream(file)) {
            byte[] bytes = new byte[(int) file.length()];
            int at = 0, read;
            while (at < bytes.length && (read = in.read(bytes, at, bytes.length - at)) > 0) at += read;
            return new Result(new JSONObject(new String(bytes, 0, at, StandardCharsets.UTF_8)));
        } catch (IOException | JSONException unreadable) {
            file.delete();
            return null;
        }
    }

    private static void save(Context context, String key, Result result) {
        File folder = folder(context);
        if (!folder.isDirectory() && !folder.mkdirs()) return;
        try (OutputStream out = new FileOutputStream(file(context, key))) {
            out.write(result.saved().toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException | JSONException unwritable) {
            return;
        }
        File[] files = folder.listFiles();
        if (files != null && files.length > MAX_FILES) {
            Arrays.sort(files, (x, y) -> Long.compare(x.lastModified(), y.lastModified()));
            for (int i = 0; i < files.length - MAX_FILES; i++) files[i].delete();
        }
    }
}
