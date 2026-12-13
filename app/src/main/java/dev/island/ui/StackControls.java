package dev.island.ui;

import android.content.Context;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import dev.island.R;

/** Immutable snapshot shared by the canvas and the accessibility menu. */
final class StackControls {
    final int count, position;
    final String badge, label;
    final IslandItem.Action back, pin, forward;

    StackControls(Context context, int count, int position, boolean pinned, String previousId, String nextId,
                  boolean showBadge, boolean showSwitcher,
                  Runnable previous, Runnable togglePin, Runnable next) {
        this.count = count;
        this.position = position;
        badge = !showBadge || count < 3 ? "" : context.getString(R.string.stack_more, count - 1);
        String name = context.getString(pinned ? R.string.unpin : R.string.pin);
        label = showSwitcher && count > 1 && togglePin != null
                ? context.getString(R.string.stack_count, position, count) : "";
        back = previous == null ? null : new IslandItem.Action(context.getString(R.string.previous_activity),
                0, null, previous, "back:" + previousId);
        forward = next == null ? null : new IslandItem.Action(context.getString(R.string.next_activity),
                0, null, next, "forward:" + nextId);
        pin = togglePin == null ? null : new IslandItem.Action(name, 0, null, togglePin, pinned ? "unpin" : "pin");
    }

    boolean hasRow() { return !label.isEmpty() && back != null && forward != null; }

    boolean same(StackControls next) {
        return next != null && count == next.count && position == next.position && badge.equals(next.badge)
                && Objects.equals(label, next.label)
                && IslandItem.Action.same(back, next.back) && IslandItem.Action.same(forward, next.forward)
                && IslandItem.Action.same(pin, next.pin);
    }

    List<IslandItem.Action> actions() {
        List<IslandItem.Action> result = new ArrayList<>(3);
        if (back != null) result.add(back);
        if (pin != null) result.add(pin);
        if (forward != null) result.add(forward);
        return result;
    }
}
