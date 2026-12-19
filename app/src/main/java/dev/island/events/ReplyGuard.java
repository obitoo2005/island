package dev.island.events;

import java.util.Objects;

/** Reject a removed, replaced or retargeted post, including notification-key reuse. */
final class ReplyGuard {
    private final String key, packageName, shortcut, signature;
    private final long posted;
    private boolean used;

    ReplyGuard(String key, String pkg, String shortcut, String signature, long posted) {
        this.key = key;
        this.packageName = pkg;
        this.shortcut = shortcut;
        this.signature = signature;
        this.posted = posted;
    }

    boolean claim(String key, String pkg, String shortcut, String signature, long posted,
                  boolean allowed, boolean sameTarget, String message) {
        return message != null && !message.trim().isEmpty() && message.length() <= 1000
                && claimAction(key, pkg, shortcut, signature, posted, allowed, sameTarget);
    }

    boolean claimAction(String key, String pkg, String shortcut, String signature, long posted,
                        boolean allowed, boolean sameTarget) {
        if (used || !allowed || !sameTarget || this.posted != posted || !this.key.equals(key)
                || !packageName.equals(pkg) || !Objects.equals(this.shortcut, shortcut)
                || !this.signature.equals(signature)) return false;
        used = true;
        return true;
    }
}
