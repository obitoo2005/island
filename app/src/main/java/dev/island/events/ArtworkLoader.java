package dev.island.events;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** Only the newest image per post/session waits behind the current decode. Main-thread API. */
final class ArtworkLoader {
    private final Handler main;
    private final HandlerThread thread = new HandlerThread("island-images", Process.THREAD_PRIORITY_BACKGROUND);
    private final Handler background;
    private final Map<Object,Runnable> pending = new LinkedHashMap<>();
    private boolean busy;
    private int generation;

    ArtworkLoader(Handler main) {
        this.main = main;
        thread.start();
        background = new Handler(thread.getLooper());
    }

    void load(Object key, Supplier<Bitmap> load, boolean tint, BiConsumer<Bitmap,Integer> apply) {
        int current = generation;
        pending.remove(key);
        if (pending.size() >= 16) pending.remove(pending.keySet().iterator().next());
        pending.put(key, () -> {
            Bitmap image = null;
            int color = 0;
            try {
                image = load.get();
                if (tint && image != null) color = Artwork.accent(image);
            } catch (RuntimeException ignored) { /* Unavailable artwork uses the app icon. */ }
            Bitmap ready = image;
            int accent = color;
            main.post(() -> {
                busy = false;
                if (current == generation && !pending.containsKey(key)) apply.accept(ready, accent);
                dispatch();
            });
        });
        dispatch();
    }

    private void dispatch() {
        if (busy || pending.isEmpty()) return;
        Object next = pending.keySet().iterator().next();
        busy = background.post(pending.remove(next));
    }

    void cancel(Object key) { pending.remove(key); }

    void clear() {
        generation++;
        pending.clear();
    }

    void close() {
        clear();
        thread.quitSafely();
    }
}
