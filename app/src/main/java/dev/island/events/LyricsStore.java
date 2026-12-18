package dev.island.events;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.DocumentsContract;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import dev.island.IslandHub;

/**
 * Finds lyrics for the playing track in one folder that the user picked with Android's file
 * picker. Andronymic needs no storage permission for this: the picker grants read access to that
 * folder alone, and the user can revoke it by choosing "Stop using lyrics".
 */
public final class LyricsStore {
    public static final String ENABLED = "lyrics";
    public static final String FOLDER = "lyrics_folder";
    /** How long a folder listing, or a track without lyrics, is trusted before looking again. */
    private static final long STALE = 5 * 60_000L;
    private static final Object NONE = new Object();

    private static final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "andronymic-lyrics");
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final Map<String, Object> found = new LinkedHashMap<>(8, .75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Object> eldest) {
            return size() > 8;
        }
    };
    private static final Map<String, Long> checked = new LinkedHashMap<>();
    private static final List<String> pending = new ArrayList<>();
    private static String listedFolder;
    private static List<String[]> listing;
    private static long listedAt;

    private LyricsStore() {
    }

    /** The folder to read, or null when lyrics are off or no folder was picked. */
    public static String folder(SharedPreferences prefs) {
        return prefs.getBoolean(ENABLED, false) ? prefs.getString(FOLDER, null) : null;
    }

    /** The lyrics for this track, or null while they are looked up or when there are none. Never blocks. */
    public static Lyrics find(Context context, String folder, String title, String artist) {
        if (folder == null || title == null || title.isEmpty()) return null;
        String key = folder + '\n' + artist + '\n' + title;
        synchronized (found) {
            Object known = found.get(key);
            if (known instanceof Lyrics) return (Lyrics) known;
            Long when = checked.get(key);
            if (known == NONE && when != null && SystemClock.elapsedRealtime() - when < STALE) return null;
            if (pending.contains(key)) return null;
            pending.add(key);
        }
        ContentResolver resolver = context.getApplicationContext().getContentResolver();
        worker.execute(() -> {
            Lyrics lyrics = load(resolver, Uri.parse(folder), title, artist);
            synchronized (found) {
                pending.remove(key);
                found.put(key, lyrics == null ? NONE : lyrics);
                checked.put(key, SystemClock.elapsedRealtime());
                if (checked.size() > 32) checked.remove(checked.keySet().iterator().next());
            }
            if (lyrics != null) main.post(IslandHub::refresh);
        });
        return null;
    }

    /** Forgets every cached listing and result, for a new folder or when lyrics are turned off. */
    public static void forget() {
        synchronized (found) {
            found.clear();
            checked.clear();
            listing = null;
            listedFolder = null;
        }
    }

    private static Lyrics load(ContentResolver resolver, Uri tree, String title, String artist) {
        try {
            List<String[]> files = list(resolver, tree);
            List<String> names = new ArrayList<>(files.size());
            for (String[] file : files) names.add(file[1]);
            int index = Lyrics.match(title, artist, names);
            if (index < 0) return null;
            Uri document = DocumentsContract.buildDocumentUriUsingTree(tree, files.get(index)[0]);
            try (InputStream in = resolver.openInputStream(document)) {
                if (in == null) return null;
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) > 0) {
                    out.write(buffer, 0, read);
                    if (out.size() > Lyrics.MAX_BYTES) return null;
                }
                return Lyrics.parse(out.toString(StandardCharsets.UTF_8.name()));
            }
        } catch (Exception unavailable) {
            // A revoked folder, a removed card or an unreadable file means no lyrics, not a crash.
            return null;
        }
    }

    /** The folder's files as {document id, display name}, refreshed every few minutes. */
    private static List<String[]> list(ContentResolver resolver, Uri tree) {
        synchronized (found) {
            if (listing != null && tree.toString().equals(listedFolder)
                    && SystemClock.elapsedRealtime() - listedAt < STALE) {
                return listing;
            }
        }
        List<String[]> files = new ArrayList<>();
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree));
        try (Cursor cursor = resolver.query(children, new String[]{
                DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            while (cursor != null && cursor.moveToNext() && files.size() < 5000) {
                String name = cursor.getString(1);
                if (name != null && name.toLowerCase(java.util.Locale.ROOT).endsWith(".lrc")) {
                    files.add(new String[]{cursor.getString(0), name});
                }
            }
        }
        synchronized (found) {
            listing = files;
            listedFolder = tree.toString();
            listedAt = SystemClock.elapsedRealtime();
        }
        return files;
    }
}
