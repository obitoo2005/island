package dev.island.events;

import android.app.Notification;
import android.app.PendingIntent;
import android.app.Person;
import android.app.RemoteInput;
import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.StatusBarNotification;

import dev.island.ReplyActivity;
import dev.island.ui.IslandItem;

/** Turns a chat, email or other message notification into a banner with Reply and Mark as read. */
final class Messages {
    private Messages() {}

    /** True for notifications that read as a message from someone. */
    static boolean isMessage(Notification n) {
        if (Notification.CATEGORY_MESSAGE.equals(n.category) || Notification.CATEGORY_EMAIL.equals(n.category)) {
            return true;
        }
        String template = n.extras.getString(Notification.EXTRA_TEMPLATE);
        return template != null && template.endsWith("MessagingStyle") || replyAction(n) != null;
    }

    /** The text the banner would show, used to tell a new message from a repost of the same one. */
    private static final java.util.regex.Pattern AMOUNT = java.util.regex.Pattern.compile(
            "[$€£¥₹₽]\\s?\\d(?:[\\d.,]*\\d)?|\\d(?:[\\d.,]*\\d)?\\s?(?:USD|EUR|GBP|INR|RUB|TRY|UAH|KZT|IDR|BRL|€|₽|₹|zł|kr)");

    /** A money amount such as "$4.50" in a wallet's receipt, or null when there is none. */
    static String amount(String text) {
        java.util.regex.Matcher match = AMOUNT.matcher(text);
        return match.find() ? match.group().trim() : null;
    }

    static String fingerprint(Notification n) {
        Bundle last = lastMessage(n.extras);
        CharSequence text = last != null ? last.getCharSequence("text")
                : n.extras.getCharSequence(Notification.EXTRA_TEXT);
        CharSequence title = n.extras.getCharSequence(Notification.EXTRA_TITLE);
        return String.valueOf(title) + '\n' + text;
    }

    static IslandItem build(Context context, StatusBarNotification sbn, String appLabel, Drawable appIcon,
            boolean showText, Runnable dismiss) {
        Notification n = sbn.getNotification();
        Bundle e = n.extras;
        String title = text(e.getCharSequence(Notification.EXTRA_TITLE));
        String body = text(e.getCharSequence(Notification.EXTRA_TEXT));
        Icon picture = null;
        Bundle last = lastMessage(e);
        if (last != null) {
            Person sender = sender(last);
            String name = sender != null && sender.getName() != null ? sender.getName().toString()
                    : text(last.getCharSequence("sender"));
            String said = text(last.getCharSequence("text"));
            String conversation = text(e.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE));
            boolean group = e.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION) && !conversation.isEmpty();
            if (!said.isEmpty()) body = group && !name.isEmpty() ? name + ": " + said : said;
            if (group) {
                title = conversation;
            } else if (!name.isEmpty()) {
                title = name;
            }
            if (sender != null) picture = sender.getIcon();
        }
        if (picture == null) picture = n.getLargeIcon();
        if (title.isEmpty()) title = appLabel;
        if (!showText) body = "New message";
        Drawable avatar = null;
        if (picture != null) {
            try {
                avatar = picture.loadDrawable(context);
            } catch (RuntimeException unreadable) {
                avatar = null;
            }
        }

        IslandItem.Builder item = new IslandItem.Builder("message:" + sbn.getKey(), IslandItem.MESSAGE)
                .title(title)
                .subtitle(body)
                .packageName(sbn.getPackageName())
                .icon(appIcon)
                .avatar(avatar)
                .banner(true)
                .open(n.contentIntent)
                .dismiss(dismiss);
        Notification.Action reply = replyAction(n);
        if (reply != null) {
            RemoteInput input = freeForm(reply);
            PendingIntent compose = ReplyActivity.intent(context, sbn.getKey(), title, reply.actionIntent, input);
            item.action(new IslandItem.Action("Reply", IslandItem.Action.REPLY, compose, null));
        }
        if (n.actions != null) {
            for (Notification.Action action : n.actions) {
                if (action != null && action.actionIntent != null
                        && action.getSemanticAction() == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ) {
                    item.action(new IslandItem.Action("Mark as read", IslandItem.Action.MARK_READ,
                            action.actionIntent, null));
                    break;
                }
            }
        }
        return item.build();
    }

    static Notification.Action replyAction(Notification n) {
        if (n.actions == null) return null;
        Notification.Action fallback = null;
        for (Notification.Action action : n.actions) {
            if (action == null || action.actionIntent == null || freeForm(action) == null) continue;
            if (action.getSemanticAction() == Notification.Action.SEMANTIC_ACTION_REPLY) return action;
            if (fallback == null) fallback = action;
        }
        return fallback;
    }

    private static RemoteInput freeForm(Notification.Action action) {
        RemoteInput[] inputs = action.getRemoteInputs();
        if (inputs == null) return null;
        for (RemoteInput input : inputs) {
            if (input != null && input.getAllowFreeFormInput() && !input.isDataOnly()) return input;
        }
        return null;
    }

    private static Bundle lastMessage(Bundle extras) {
        Parcelable[] messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
        if (messages == null || messages.length == 0) return null;
        Parcelable last = messages[messages.length - 1];
        return last instanceof Bundle ? (Bundle) last : null;
    }

    private static Person sender(Bundle message) {
        try {
            return Build.VERSION.SDK_INT >= 33 ? message.getParcelable("sender_person", Person.class)
                    : message.getParcelable("sender_person");
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    private static String text(CharSequence value) {
        return value == null ? "" : value.subSequence(0, Math.min(240, value.length())).toString().trim();
    }
}
