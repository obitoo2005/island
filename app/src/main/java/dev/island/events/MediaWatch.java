package dev.island.events;

/** A notification listener can be bound before Android accepts media access. */
final class MediaWatch {
    interface Source {
        void subscribe();
        void read();
        void unsubscribe();
    }

    private static final long[] RETRIES = {350, 1_000, 3_000, 8_000, 20_000};
    private final Source source;
    private boolean subscribed;
    private boolean ready;
    private int failures;
    private long lastRead = -2_000;

    MediaWatch(Source source) {
        this.source = source;
    }

    boolean ready() { return ready; }

    /** Subscribe before reading to close the gap between the snapshot and future changes.
     * A failed subscription must not prevent a snapshot, or vice versa. */
    long sync(long now) {
        lastRead = now;
        if (!subscribed) {
            try {
                source.subscribe();
                subscribed = true;
            } catch (SecurityException | IllegalStateException unavailable) {
                // A new or just-restored grant can take time to reach the media service.
            }
        }
        try {
            source.read();
            ready = subscribed;
        } catch (SecurityException | IllegalStateException unavailable) {
            ready = false;
        }
        if (ready) failures = 0;
        return ready || failures >= RETRIES.length ? -1 : RETRIES[failures++];
    }

    /** Give the normal session callback time to arrive. Rate-limit missing-player posts. */
    long hintDelay(long now) {
        return Math.max(200, lastRead + 2_000 - now);
    }

    void stop() {
        if (subscribed) {
            try {
                source.unsubscribe();
            } catch (SecurityException | IllegalStateException unavailable) {
                // Android may have revoked the listener already.
            }
        }
        subscribed = ready = false;
        failures = 0;
        lastRead = -2_000;
    }
}
