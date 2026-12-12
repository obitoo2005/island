package dev.island.ui;

import java.util.Set;

/** A pin is session-local and never stores notification IDs on disk. */
final class PinnedActivity {
    private String id;

    void clear() { id = null; }
    boolean is(String item) { return id != null && id.equals(item); }
    void toggle(String item) { id = is(item) ? null : item; }

    String preferred(Set<String> active, String call, String inspecting) {
        if (id != null && !active.contains(id)) clear();
        if (id == null) return null;
        if (call != null) return call;
        if (inspecting != null && active.contains(inspecting)) return inspecting;
        return id;
    }
}
