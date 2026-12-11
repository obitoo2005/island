package dev.island.ui;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Arbitrates competing live activities by relevance score, enforces the 8-hour live-activity cap,
 * tracks user-muted single activities, and manages selection and expansion state.
 */
public final class IslandStateController {
    /** Spec §8.2: 8-hour cap on non-media Live Activities to prevent stale clutter or OLED burn-in. */
    public static final long MAX_LIVE_AGE_MS = 8L * 60L * 60L * 1000L;

    public static final class UpdateResult {
        public final List<IslandItem> visibleItems;
        public final IslandItem primary;
        public final IslandItem secondary;
        public final String newlyArrivedId;
        public final String newlyArrivedKind;
        public final boolean expanded;
        public final boolean autoExpanded;
        public final long nextEvictionMs;

        UpdateResult(List<IslandItem> visibleItems, IslandItem primary, IslandItem secondary,
                String newlyArrivedId, String newlyArrivedKind, boolean expanded, boolean autoExpanded,
                long nextEvictionMs) {
            this.visibleItems = visibleItems;
            this.primary = primary;
            this.secondary = secondary;
            this.newlyArrivedId = newlyArrivedId;
            this.newlyArrivedKind = newlyArrivedKind;
            this.expanded = expanded;
            this.autoExpanded = autoExpanded;
            this.nextEvictionMs = nextEvictionMs;
        }
    }

    private final Set<String> known = new HashSet<>();
    private final Map<String, String> muted = new HashMap<>();
    private final Set<String> autoExpandedIds = new HashSet<>();
    private List<IslandItem> visible = Collections.emptyList();
    private String selectedId;
    private boolean userExpanded;

    public UpdateResult update(List<IslandItem> rawItems, long nowElapsedMs) {
        List<IslandItem> incoming = rawItems == null ? Collections.emptyList() : rawItems;
        Set<String> presentRawIds = new HashSet<>(incoming.size());
        for (IslandItem item : incoming) {
            presentRawIds.add(item.id);
        }
        // Clear mute entries once the underlying notification/activity leaves.
        muted.keySet().retainAll(presentRawIds);
        autoExpandedIds.retainAll(presentRawIds);

        List<IslandItem> filtered = new ArrayList<>(incoming.size());
        long nextEviction = Long.MAX_VALUE;
        for (IslandItem item : incoming) {
            if (isExpired(item, nowElapsedMs)) {
                continue;
            }
            if (!IslandItem.MEDIA.equals(item.kind) && !item.isTransient() && item.firstSeenElapsed > 0) {
                long remaining = MAX_LIVE_AGE_MS - Math.max(0L, nowElapsedMs - item.firstSeenElapsed);
                if (remaining > 0) {
                    nextEviction = Math.min(nextEviction, remaining);
                }
            }
            String mutedSig = muted.get(item.id);
            if (mutedSig != null) {
                if (mutedSig.equals(item.contentSignature)) {
                    continue;
                }
                // Activity changed meaningfully while muted: surface the updated state.
                muted.remove(item.id);
            }
            filtered.add(item);
        }

        // Highest relevance score first; equal scores preserve incoming order.
        filtered.sort((a, b) -> Integer.compare(b.relevanceScore, a.relevanceScore));
        visible = Collections.unmodifiableList(filtered);

        String arrivedId = null;
        String arrivedKind = null;
        Set<String> visibleIds = new HashSet<>(visible.size());
        for (IslandItem item : visible) {
            visibleIds.add(item.id);
            if (arrivedId == null && !known.contains(item.id)) {
                arrivedId = item.id;
                arrivedKind = item.kind;
            }
        }
        known.clear();
        known.addAll(visibleIds);

        if (arrivedId != null) {
            int at = indexOf(arrivedId);
            int selected = indexOf(selectedId);
            IslandItem arrivedItem = visible.get(at);
            boolean higherPriority = selected < 0 || at < selected;
            boolean transientInterrupt = arrivedItem.isTransient() && !userExpanded && selected >= 0
                    && visible.get(selected).relevanceScore < IslandItem.PRIORITY_HIGH;
            if (higherPriority || transientInterrupt) {
                if (userExpanded && selected >= 0) {
                    userExpanded = false;
                }
                selectedId = arrivedId;
            }
        }
        if (indexOf(selectedId) < 0) {
            selectedId = visible.isEmpty() ? null : visible.get(0).id;
            userExpanded = false;
        }

        boolean autoExpanded = false;
        IslandItem primary = primary();
        if (primary != null && IslandItem.CALL.equals(primary.kind)) {
            if (primary.incoming) {
                if (!autoExpandedIds.contains(primary.id)) {
                    autoExpandedIds.add(primary.id);
                    userExpanded = true;
                    autoExpanded = true;
                }
            } else if (autoExpandedIds.remove(primary.id)) {
                // Call moved from incoming ringing to active ongoing: settle to compact pill.
                userExpanded = false;
            }
        }
        // Clean up call auto-expand markers if the item is no longer incoming.
        Iterator<String> it = autoExpandedIds.iterator();
        while (it.hasNext()) {
            String id = it.next();
            int idx = indexOf(id);
            if (idx < 0 || !visible.get(idx).incoming) {
                it.remove();
            }
        }

        return new UpdateResult(visible, primary, secondaryFor(primary), arrivedId, arrivedKind,
                userExpanded, autoExpanded, nextEviction);
    }

    public static boolean isExpired(IslandItem item, long nowElapsedMs) {
        if (item == null || IslandItem.MEDIA.equals(item.kind) || item.isTransient()) {
            return false;
        }
        return item.firstSeenElapsed > 0 && (nowElapsedMs - item.firstSeenElapsed) >= MAX_LIVE_AGE_MS;
    }

    public IslandItem primary() {
        int index = indexOf(selectedId);
        return index < 0 ? null : visible.get(index);
    }

    public IslandItem secondaryFor(IslandItem primary) {
        if (primary == null) {
            return null;
        }
        for (IslandItem item : visible) {
            if (!IslandItem.same(item, primary)) {
                return item;
            }
        }
        return null;
    }

    public int count() {
        return visible.size();
    }

    public List<IslandItem> items() {
        return visible;
    }

    public String selectedId() {
        return selectedId;
    }

    public boolean isExpanded() {
        return userExpanded;
    }

    public void expand(String id) {
        if (indexOf(id) >= 0) {
            selectedId = id;
            userExpanded = true;
        }
    }

    public void collapse() {
        userExpanded = false;
    }

    public boolean cycle(int direction) {
        if (visible.size() <= 1) {
            return false;
        }
        int index = indexOf(selectedId);
        if (index < 0) {
            return false;
        }
        int step = direction >= 0 ? 1 : -1;
        selectedId = visible.get(Math.floorMod(index + step, visible.size())).id;
        return true;
    }

    /** Hides an activity from the island without cancelling the underlying notification/media. */
    public boolean mute(IslandItem item) {
        if (item == null) {
            return false;
        }
        muted.put(item.id, item.contentSignature);
        userExpanded = false;
        return true;
    }

    public boolean isMuted(String id) {
        return muted.containsKey(id);
    }

    public void clearAll() {
        known.clear();
        muted.clear();
        autoExpandedIds.clear();
        visible = Collections.emptyList();
        selectedId = null;
        userExpanded = false;
    }

    private int indexOf(String id) {
        if (id != null) {
            for (int i = 0; i < visible.size(); i++) {
                if (visible.get(i).id.equals(id)) {
                    return i;
                }
            }
        }
        return -1;
    }
}
