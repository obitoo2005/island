package dev.island.events;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;

import dev.island.Compat;

/** Keep only the originating app's free-form text action. Never invoke it on discovery. */
final class DirectReply {
    private final PendingIntent target;
    private final RemoteInput input;

    private DirectReply(PendingIntent target, RemoteInput input) {
        this.target = target;
        this.input = input;
    }

    static DirectReply find(StatusBarNotification post) {
        Notification n = post.getNotification();
        if (n.actions == null || (n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return null;
        boolean chat = Notification.CATEGORY_MESSAGE.equals(n.category)
                || n.extras.containsKey(Notification.EXTRA_MESSAGES);
        // Android 10 and 11 cannot report these PendingIntent details. Their notification shade
        // sends replies to the same actions. Replies already require an unlocked phone.
        boolean details = Compat.INTENT_DETAILS;
        for (Notification.Action action : n.actions) {
            if (action == null || details && action.isAuthenticationRequired() || action.getRemoteInputs() == null) continue;
            int semantic = action.getSemanticAction();
            if (semantic != Notification.Action.SEMANTIC_ACTION_REPLY
                    && !(chat && semantic == Notification.Action.SEMANTIC_ACTION_NONE)) continue;
            PendingIntent intent = action.actionIntent;
            if (intent == null || details && (intent.isActivity() || intent.isImmutable())
                    || !post.getPackageName().equals(intent.getCreatorPackage())
                    || !post.getUser().equals(intent.getCreatorUserHandle())) continue;
            for (RemoteInput input : action.getRemoteInputs()) {
                if (input != null && input.getAllowFreeFormInput() && !input.getResultKey().isEmpty()) {
                    return new DirectReply(intent, input);
                }
            }
        }
        return null;
    }

    boolean matches(DirectReply other) {
        return other != null && target.equals(other.target) && input.getResultKey().equals(other.input.getResultKey());
    }

    void send(Context context, String message) throws PendingIntent.CanceledException {
        Intent fill = new Intent();
        Bundle results = new Bundle();
        results.putCharSequence(input.getResultKey(), message);
        RemoteInput.addResultsToIntent(new RemoteInput[]{input}, fill, results);
        RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT);
        target.send(context, 0, fill);
    }
}
