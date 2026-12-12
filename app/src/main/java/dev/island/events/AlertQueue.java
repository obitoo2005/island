package dev.island.events;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.function.Predicate;

/** One visible banner, three waiting conversations. Owned by the listener's main thread. */
final class AlertQueue<T> {
    private static final int LIMIT = 4;
    private static final long STALE_MS = 15_000;
    private final LinkedHashMap<String, Entry<T>> cards = new LinkedHashMap<>();
    // Only retained while unlocked. No notification text is persisted.
    private final LinkedHashMap<String, String> seen = new LinkedHashMap<>();

    private static final class Entry<T> {
        String key;
        T item;
        long posted;
        long until;
    }

    static boolean eligible(int mode, int importance, boolean allowed, boolean suspended,
                            boolean secret, boolean blocked) {
        return mode != 0 && importance >= (mode == 1 ? 4 : 3)
                && allowed && !suspended && !secret && !blocked;
    }

    void remember(String key, String signature) {
        seen.remove(key);
        seen.put(key, signature);
        if (seen.size() > 128) seen.remove(seen.keySet().iterator().next());
    }

    /** Reposts refresh the tap target but never extend the deadline for unchanged content. */
    void offer(String key, String conversation, String signature, boolean once, T item, long now) {
        Entry<T> old = cards.get(conversation);
        boolean quiet = seen.containsKey(key) && (once || signature.equals(seen.get(key)));
        remember(key, signature);
        // A reused Android key must never leave a tap target in the previous conversation.
        cards.entrySet().removeIf(e -> !e.getKey().equals(conversation) && e.getValue().key.equals(key));
        if (quiet && (old == null || !old.key.equals(key))) return;
        if (old == null) {
            if (cards.size() >= LIMIT) {
                Iterator<String> it = cards.keySet().iterator();
                it.next(); // preserve the visible card
                it.next();
                it.remove();
            }
            old = new Entry<>();
            cards.put(conversation, old);
        }
        old.item = item;
        old.key = key;
        if (!quiet) {
            old.posted = now;
            old.until = 0;
        }
    }

    T current(long now, long duration) {
        while (!cards.isEmpty()) {
            Entry<T> first = cards.values().iterator().next();
            if (first.until == 0 && now - first.posted < STALE_MS) first.until = now + duration;
            if (first.until > now) return first.item;
            cards.remove(cards.keySet().iterator().next());
        }
        return null;
    }

    long deadline() {
        return cards.isEmpty() ? Long.MAX_VALUE : cards.values().iterator().next().until;
    }

    boolean dismiss(T item) {
        return cards.values().removeIf(e -> e.item == item);
    }

    boolean contains(T item) {
        for (Entry<T> e : cards.values()) if (e.item == item) return true;
        return false;
    }

    boolean remove(String key) {
        seen.remove(key);
        return silence(key);
    }

    boolean silence(String key) {
        return cards.values().removeIf(e -> e.key.equals(key));
    }

    boolean retain(Predicate<String> allowed) {
        return cards.values().removeIf(e -> !allowed.test(e.key));
    }

    void clearCards() {
        cards.clear();
    }

    void clear() {
        clearCards();
        seen.clear();
    }
}
