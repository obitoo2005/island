package dev.island.ui;

/** Preserve a manually chosen live activity across a succession of transient cards. */
final class FocusHistory {
    private String previous;
    private boolean expanded;
    private String playing;

    /** Both orders of Android's pause/start callbacks are possible. Only follow a
     * change in playback, so a manual swipe to a paused session survives metadata ticks. */
    boolean followPlayback(String leader, boolean wasPlaying, boolean selectedPlaying, boolean pinned) {
        boolean changed = leader != null && !leader.equals(playing);
        playing = leader;
        return !pinned && leader != null && !selectedPlaying && (changed || wasPlaying);
    }

    void reset() {
        clear();
        playing = null;
    }

    void interrupt(String id, boolean wasExpanded) {
        if (previous == null && id != null) {
            previous = id;
            expanded = wasExpanded;
        }
    }

    String previous() { return previous; }
    boolean wasExpanded() { return expanded; }

    void clear() {
        previous = null;
        expanded = false;
    }
}
