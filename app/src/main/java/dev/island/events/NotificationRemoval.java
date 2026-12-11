package dev.island.events;

/**
 * Android 14+ notification removal reasons that mean the user or the system dismissed the
 * notification, so its island activity must be evicted. Kept framework-free for JVM tests; the
 * values mirror {@code NotificationListenerService.REASON_*}.
 */
public final class NotificationRemoval {
    public static final int REASON_CANCEL = 2;
    public static final int REASON_CANCEL_ALL = 3;
    public static final int REASON_APP_CANCEL = 8;
    public static final int REASON_TIMEOUT = 19;

    private NotificationRemoval() {}

    public static boolean shouldEvict(int reason) {
        return reason == REASON_CANCEL || reason == REASON_CANCEL_ALL
                || reason == REASON_APP_CANCEL || reason == REASON_TIMEOUT;
    }
}
