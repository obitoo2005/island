package dev.island.advanced;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.telecom.PhoneAccount;
import android.telecom.PhoneAccountHandle;
import android.telecom.TelecomManager;
import android.util.LruCache;

import java.io.InputStream;
import java.util.List;

import dev.island.events.CallerInfo;

/**
 * Optional caller details for the Advanced build.
 *
 * <p>Contacts: one lookup of one number or one contact link that the call's own notification
 * names, returning only the display name and the thumbnail photo. The whole address book is never
 * read, listed or searched by name.
 *
 * <p>Call log: only the newest entry, and only within two minutes of a call ending, to say how the
 * call ended, how long it lasted and on which SIM. Missed calls are counted among the newest twenty
 * entries of the last day that Android still marks as new. Nothing is stored beyond a small
 * in-memory cache that is cleared when either permission changes, and nothing is sent anywhere.
 */
public final class CallerDetails {
    public static final String CONTACTS = "event_caller_contacts";
    public static final String CALL_LOG = "event_call_log";

    private static final int PHOTO = 192;
    private static final LruCache<String, CallerInfo> cache = new LruCache<>(16);
    private static final CallerInfo NONE = new CallerInfo(null, null);

    private CallerDetails() {}

    /** Drops every cached name and photo. */
    public static void forget() {
        cache.evictAll();
    }

    public static CallerInfo lookup(Context context, String personUri, String title) {
        if (!OptionalEvents.ready(context, CONTACTS)) return null;
        String key = personUri != null && personUri.startsWith("content:") ? personUri : number(personUri, title);
        if (key == null) return null;
        CallerInfo known = cache.get(key);
        if (known != null) return known == NONE ? null : known;
        CallerInfo found;
        try {
            found = key.startsWith("content:") ? byContact(context, Uri.parse(key)) : byNumber(context, key);
        } catch (RuntimeException withdrawn) {
            // The permission was taken back, or the contacts provider is gone.
            return null;
        }
        cache.put(key, found == null ? NONE : found);
        return found;
    }

    /** The dialable number in a {@code tel:} link, or a title that is itself a number. */
    static String number(String uri, String title) {
        if (uri != null && uri.startsWith("tel:")) {
            String n = Uri.decode(uri.substring(4)).trim();
            return n.length() <= 64 && CallerInfo.looksLikeNumber(n) ? n : null;
        }
        return CallerInfo.looksLikeNumber(title) ? title.trim() : null;
    }

    private static CallerInfo byNumber(Context context, String number) {
        Uri uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number));
        return read(context, uri, ContactsContract.PhoneLookup.DISPLAY_NAME,
                ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI);
    }

    private static CallerInfo byContact(Context context, Uri contact) {
        if (!ContactsContract.AUTHORITY.equals(contact.getAuthority()) || contact.getQuery() != null) return null;
        List<String> parts = contact.getPathSegments();
        if (parts.size() < 2 || !"contacts".equals(parts.get(0))) return null;
        boolean single = parts.size() == 2 && parts.get(1).matches("[0-9]+");
        boolean lookup = (parts.size() == 3 || parts.size() == 4) && "lookup".equals(parts.get(1));
        if (!single && !lookup) return null;
        return read(context, contact, ContactsContract.Contacts.DISPLAY_NAME,
                ContactsContract.Contacts.PHOTO_THUMBNAIL_URI);
    }

    private static CallerInfo read(Context context, Uri uri, String nameColumn, String photoColumn) {
        ContentResolver resolver = context.getContentResolver();
        try (Cursor row = resolver.query(uri, new String[] {nameColumn, photoColumn}, null, null, null)) {
            if (row == null || !row.moveToFirst()) return null;
            String name = row.getString(0);
            String photo = row.getString(1);
            return new CallerInfo(name == null || name.trim().isEmpty() ? null : name,
                    photo == null ? null : photo(resolver, Uri.parse(photo)));
        }
    }

    private static Bitmap photo(ContentResolver resolver, Uri uri) {
        if (!"content".equals(uri.getScheme()) || !ContactsContract.AUTHORITY.equals(uri.getAuthority())) return null;
        try (InputStream in = resolver.openInputStream(uri)) {
            if (in == null) return null;
            Bitmap bitmap = BitmapFactory.decodeStream(in);
            if (bitmap == null) return null;
            int side = Math.max(bitmap.getWidth(), bitmap.getHeight());
            if (side <= PHOTO) return bitmap;
            float scale = PHOTO / (float) side;
            return Bitmap.createScaledBitmap(bitmap, Math.max(1, Math.round(bitmap.getWidth() * scale)),
                    Math.max(1, Math.round(bitmap.getHeight() * scale)), true);
        } catch (Exception unreadable) {
            return null;
        }
    }

    /** How the newest call ended, read from the call log's newest entry. */
    public static final class LastCall {
        public final int type;
        public final long seconds;
        /** The contact's name, or the number when it is not a contact, or null when withheld. */
        public final String who;
        /** The SIM or calling account's label when the phone has more than one, else null. */
        public final String line;
        /** New missed calls in the last day, this one included. */
        public final int missed;

        LastCall(int type, long seconds, String who, String line, int missed) {
            this.type = type;
            this.seconds = seconds;
            this.who = who;
            this.line = line;
            this.missed = missed;
        }

        public boolean outgoing() { return type == CallLog.Calls.OUTGOING_TYPE; }

        public boolean missed() {
            return type == CallLog.Calls.MISSED_TYPE;
        }

        public boolean declined() {
            return type == CallLog.Calls.REJECTED_TYPE || type == CallLog.Calls.BLOCKED_TYPE;
        }
    }

    /** The newest call log entry if it ended within two minutes of {@code endedAt}, else null. */
    public static LastCall lastCall(Context context, long endedAt) {
        if (!OptionalEvents.ready(context, CALL_LOG)) return null;
        Uri newest = CallLog.Calls.CONTENT_URI.buildUpon()
                .appendQueryParameter(CallLog.Calls.LIMIT_PARAM_KEY, "1").build();
        String[] columns = {CallLog.Calls.TYPE, CallLog.Calls.DURATION, CallLog.Calls.DATE,
                CallLog.Calls.CACHED_NAME, CallLog.Calls.NUMBER, CallLog.Calls.PHONE_ACCOUNT_COMPONENT_NAME,
                CallLog.Calls.PHONE_ACCOUNT_ID};
        try (Cursor row = context.getContentResolver().query(newest, columns, null, null,
                CallLog.Calls.DATE + " DESC")) {
            if (row == null || !row.moveToFirst()) return null;
            int type = row.getInt(0);
            long seconds = row.getLong(1);
            long started = row.getLong(2);
            // The entry is dated when the call started, so it must end near the moment we saw.
            if (Math.abs(started + seconds * 1_000L - endedAt) > 120_000L) return null;
            String name = row.getString(3);
            String number = row.getString(4);
            String who = name != null && !name.trim().isEmpty() ? name
                    : number != null && !number.trim().isEmpty() ? android.telephony.PhoneNumberUtils.formatNumber(
                            number, java.util.Locale.getDefault().getCountry()) : null;
            if (who == null && number != null && !number.trim().isEmpty()) who = number;
            String line = line(context, row.getString(5), row.getString(6));
            int missed = type == CallLog.Calls.MISSED_TYPE ? Math.max(1, missedCount(context)) : 0;
            return new LastCall(type, seconds, who, line, missed);
        } catch (RuntimeException withdrawn) {
            return null;
        }
    }

    private static int missedCount(Context context) {
        Uri recent = CallLog.Calls.CONTENT_URI.buildUpon()
                .appendQueryParameter(CallLog.Calls.LIMIT_PARAM_KEY, "20").build();
        long since = System.currentTimeMillis() - 24L * 3_600_000L;
        try (Cursor rows = context.getContentResolver().query(recent, new String[] {CallLog.Calls._ID},
                CallLog.Calls.TYPE + "=? AND " + CallLog.Calls.NEW + "=1 AND " + CallLog.Calls.DATE + ">?",
                new String[] {String.valueOf(CallLog.Calls.MISSED_TYPE), String.valueOf(since)},
                CallLog.Calls.DATE + " DESC")) {
            return rows == null ? 0 : rows.getCount();
        } catch (RuntimeException withdrawn) {
            return 0;
        }
    }

    /** A calling account's label, only when several can place calls (two SIMs, or a SIM and VoIP). */
    private static String line(Context context, String component, String id) {
        if (component == null || id == null) return null;
        TelecomManager telecom = context.getSystemService(TelecomManager.class);
        if (telecom == null || context.checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) return null;
        try {
            List<PhoneAccountHandle> accounts = telecom.getCallCapablePhoneAccounts();
            if (accounts == null || accounts.size() < 2) return null;
            ComponentName name = ComponentName.unflattenFromString(component);
            if (name == null) return null;
            PhoneAccount account = telecom.getPhoneAccount(new PhoneAccountHandle(name, id));
            CharSequence label = account == null ? null : account.getLabel();
            return label == null || label.toString().trim().isEmpty() ? null : label.toString();
        } catch (SecurityException | IllegalArgumentException withdrawn) {
            // The phone permission was taken back, or the account is gone.
            return null;
        }
    }
}
