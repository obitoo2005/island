package dev.island.ui;

/** Preserve a manually chosen live activity across a succession of transient cards. */
final class FocusHistory {
    private String previous;
    private boolean expanded;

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
