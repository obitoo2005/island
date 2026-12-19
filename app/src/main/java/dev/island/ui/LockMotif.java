package dev.island.ui;

/**
 * Decides when the island shows the padlock and when it plays the unlock motif. Pure Java so the
 * lock and unlock rules can be tested without a device.
 *
 * <p>The unlock motif plays when both lock flags clear after a visible keyguard or a pending
 * USER_PRESENT. It never plays on a device that showed no keyguard since the screen
 * last went off, so waking a phone with no lock screen, or within its lock delay, shows nothing.
 */
final class LockMotif {
    static final int NONE = 0;
    /** The lock screen is showing: a closed padlock, with no other content. */
    static final int LOCKED = 1;
    /** The keyguard just went away: the padlock opens, or the unlock method's symbol settles. */
    static final int UNLOCKING = 2;

    /** How long a closed padlock is treated as having already settled when the screen wakes. */
    static final long SETTLED = 10_000L;

    private boolean keyguardSeen;
    private boolean pendingPresent;
    private boolean seenAwake;

    private long lockedSince = Long.MIN_VALUE;
    private long unlockSince = Long.MIN_VALUE;
    private long unlockUntil = Long.MIN_VALUE;
    private int method;

    // USER_PRESENT and the keyguard flags can arrive in either order. Keep the event,
    // not a running animation, while Android still considers the device locked.
    boolean requestUnlock() {
        if (!keyguardSeen || pendingPresent) return false;
        pendingPresent = true;
        return true;
    }

    boolean readyToUnlock(boolean awake, boolean locked) {
        return (pendingPresent || seenAwake) && awake && !locked;
    }

    /** Records what the renderer saw on each render. */
    void observe(boolean awake, boolean keyguardLocked) {
        if (awake && keyguardLocked) seenAwake = keyguardSeen = true;
    }

    /** The screen went off. Any motif in flight ends, and the keyguard may already be up. */
    void screenOff(boolean keyguardLocked) {
        seenAwake = false;
        pendingPresent = false;
        if (keyguardLocked) keyguardSeen = true;
        unlockUntil = Long.MIN_VALUE;
        lockedSince = Long.MIN_VALUE;
    }

    /**
     * Private mode began. When the island was already showing unlocked content, the padlock closes
     * in view; on a fresh wake it is simply shown closed.
     */
    void enterLocked(boolean wasShowingUnlocked, long now) {
        lockedSince = wasShowingUnlocked ? now : now - SETTLED;
        unlockUntil = Long.MIN_VALUE;
    }

    /**
     * Android reported that the user is present. Returns true when the unlock motif should play.
     *
     * @param symbol the method symbol to show, or 0 for the generic padlock
     */
    boolean userPresent(long now, long duration, boolean enabled, int symbol) {
        // A duplicate broadcast must neither restart nor cancel the current motif.
        if (!keyguardSeen) return false;
        seenAwake = false;
        pendingPresent = false;
        boolean show = enabled && duration > 0;
        keyguardSeen = false;
        lockedSince = Long.MIN_VALUE;
        if (show) {
            unlockSince = now;
            unlockUntil = now + duration;
            method = symbol;
        } else {
            unlockUntil = Long.MIN_VALUE;
        }
        return show;
    }

    /** Ends the unlock motif early, such as when a call needs the island. */
    void cancelUnlock() {
        unlockUntil = Long.MIN_VALUE;
    }

    int state(boolean privateMode, boolean lockEnabled, long now) {
        if (privateMode) return lockEnabled ? LOCKED : NONE;
        return now < unlockUntil ? UNLOCKING : NONE;
    }

    long lockedSince(long now) {
        return lockedSince == Long.MIN_VALUE ? now - SETTLED : lockedSince;
    }

    long unlockSince() {
        return unlockSince;
    }

    long unlockUntil() {
        return unlockUntil;
    }

    int method() {
        return method;
    }

    boolean keyguardSeen() {
        return keyguardSeen;
    }

    /** A method report older than this, when the keyguard goes away, is ignored. */
    static final long FRESH = 2_500L;
    static final int FACE = 24;
    static final int FINGERPRINT = 25;

    /** Uses a reported unlock method only when it is fresh, known and allowed. */
    static int pickMethod(int method, long reported, long now, boolean enabled) {
        if (!enabled || method != FACE && method != FINGERPRINT || reported == Long.MIN_VALUE) return 0;
        long age = now - reported;
        return age >= 0 && age <= FRESH ? method : 0;
    }
}
