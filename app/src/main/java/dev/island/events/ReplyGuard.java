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
        if (used || !allowed || !sameTarget || message == null || message.trim().isEmpty()
                || message.length() > 1000 || this.posted != posted || !this.key.equals(key)
                || !packageName.equals(pkg) || !Objects.equals(this.shortcut, shortcut)
                || !this.signature.equals(signature)) return false;
        used = true;
        return true;
    }
}
