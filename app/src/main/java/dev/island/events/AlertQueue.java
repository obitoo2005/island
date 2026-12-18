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
        long postTime;
        long until;
        int ahead;
        int messages;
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

    private boolean quiet(String key, String signature, boolean once) {
        return seen.containsKey(key) && (once || signature.equals(seen.get(key)));
    }

    int countAfter(String key, String conversation, String signature, boolean once) {
        Entry<T> old = cards.get(conversation);
        if (old == null) return 1;
        return Math.min(99, old.messages + (quiet(key, signature, once) ? 0 : 1));
    }

    int waiting() { return Math.max(0, cards.size() - 1); }

    boolean isWaiting(T item) {
        return !cards.isEmpty() && cards.values().iterator().next().item != item && contains(item);
    }

    /** Reposts refresh the tap target but never extend the deadline for unchanged content. */
    void offer(String key, String conversation, String signature, boolean once, T item, long now) {
        offer(key, conversation, signature, once, item, now, 0);
    }

    // Retain only identity and wall time for cards still pending at a delayed screen boundary.
    java.util.Map<String, Long> pendingPosts() {
        java.util.Map<String, Long> result = new java.util.HashMap<>();
        for (Entry<T> card : cards.values()) result.put(card.key, card.postTime);
        return result;
    }

    void offer(String key, String conversation, String signature, boolean once, T item, long now, long postTime) {
        Entry<T> old = cards.get(conversation);
        boolean quiet = quiet(key, signature, once);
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
            old.ahead = cards.size();
            cards.put(conversation, old);
        }
        old.postTime = postTime;
        old.item = item;
        old.key = key;
        if (!quiet) {
            old.messages = Math.min(99, old.messages + 1);
            old.posted = now;
            // Repeated updates to one conversation cannot starve waiting conversations.
            if (cards.size() == 1) old.until = 0;
        }
    }

    T current(long now, long duration) {
        while (!cards.isEmpty()) {
            Entry<T> first = cards.values().iterator().next();
            // Budget time for cards ahead of this one, with one second of scheduler
            // slack per handoff. Keep a bound for stale posts after a long interruption.
            long maxWait = Math.max(STALE_MS, first.ahead * (duration + 1_000L));
            if (first.until == 0 && now - first.posted < maxWait) first.until = now + duration;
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

    /** A completed thumbnail may update only the original, still-live card. */
    boolean replace(T expected, T next) {
        for (Entry<T> entry : cards.values()) {
            if (entry.item == expected) {
                entry.item = next;
                return true;
            }
        }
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
