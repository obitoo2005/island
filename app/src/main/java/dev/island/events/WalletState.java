package dev.island.events;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The state of a payment, read only from a known payment app's own notification. Success is
 * shown only when the app says in plain words that the payment went through, and never when
 * the same text also says it is pending, failed or needs action. Anything unclear stays a plain
 * payment card. Nothing here starts, approves or imitates a payment.
 */
public final class WalletState {
    public static final int GENERIC = 0;
    public static final int DONE = 1;
    public static final int FAILED = 2;
    public static final int PENDING = 3;
    public static final int RECEIVED = 4;
    public static final int REFUNDED = 5;
    /** The app asks the person to do something. Shown neutrally, with no button but Open. */
    public static final int ACTION = 6;

    public static final int PROCESSING = 7, CANCELLED = 8, READY = 9, CONTACTLESS = 10;
    public static final int TRANSIT = 11, KEY = 12, OPEN = 13;

    private static final Pattern EXCLUDE = words(
            "promo|offer|discount|invitation|invite|message|referral|sign up|password|newsletter|bonus|voucher|cashback|reward[s]?|win|coupon|login|sign in|otp|verification code|if you|how to");
    private static final Pattern CANCEL = words("cancelled|canceled|منسوخ");
    private static final Pattern BUSY = words("payment processing|processing (?:your )?(?:payment|transfer)|being processed|زیر عمل");
    private static final Pattern READY_WORDS = words("ready to pay|payment ready|ready to tap");
    private static final Pattern TAP = words("contactless|tap to pay|tap and pay");
    private static final Pattern TRANSIT_WORDS = words("transit pass activated|transit card used|fare deducted");
    private static final Pattern KEY_WORDS = words("digital key used|car key activated|digital key added");
    private static final Pattern OPEN_WORDS = words("wallet opened|wallet is open");

    private WalletState() {}

    private static Pattern words(String alternatives) {
        return Pattern.compile("(?<![\\p{L}])(?:" + alternatives + ")(?![\\p{L}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static final Pattern FAILED_WORDS = words(
            "failed|failure|declined|unsuccessful|not successful|was not completed|could not be completed|couldn't be completed"
            + "|rejected|reversed|not completed|not paid|not sent|not received|not credited|not approved|not processed|ناکام|nahi hua|insufficient|expired|error|denied|blocked");
    private static final Pattern PENDING_WORDS = words(
            "pending|زیر التوا|on hold|awaiting|scheduled|initiated|under review|in review");
    private static final Pattern ACTION_WORDS = words(
            "approve|confirm|verify|authori[sz]e|action required|action needed|tap to (?:pay|review|continue)|enter|requested|request from"
            + "|requests|wants to|asked you|collect request|pay now");
    private static final Pattern REFUND_WORDS = words("refunded|refund processed|refund issued|رقم واپس کر دی گئی");
    private static final Pattern RECEIVED_WORDS = words(
            "payment received|money received|received (?:pkr|rs|•••)|credited to|account credited|funds deposited|money in|رقم موصول|رقم وصول|raqm mosool");
    private static final Pattern DONE_WORDS = words(
            "payment successful|paid successfully|payment complete|payment completed|transaction successful|successfully paid"
            + "|sent successfully|transfer complete|transfer completed|you paid|you sent (?:money|pkr|rs|•••)|money sent|paid to|payment sent"
            + "|payment of .{1,24} (?:to .{1,40} )?(?:was|is) successful|payment kamyab|ادائیگی کامیاب|رقم بھیج دی گئی");

    /** Classifies a payment app's notification text. Order matters: doubt always wins over success. */
    public static int classify(String title, String text, boolean ongoing) {
        String all = ((title == null ? "" : title) + " \n " + (text == null ? "" : text)).toLowerCase(Locale.ROOT);
        if (all.trim().isEmpty() || EXCLUDE.matcher(all).find()) return GENERIC;
        if (CANCEL.matcher(all).find()) return CANCELLED;
        if (FAILED_WORDS.matcher(all).find()) return FAILED;
        if (PENDING_WORDS.matcher(all).find()) return PENDING;
        if (ACTION_WORDS.matcher(all).find()) return ACTION;
        if (BUSY.matcher(all).find()) return PROCESSING;
        if (READY_WORDS.matcher(all).find()) return READY;
        if (OPEN_WORDS.matcher(all).find()) return OPEN;
        if (ongoing || all.contains("processing") || all.contains("in progress")) return PENDING;
        if (all.contains("?") || all.contains("؟") || all.contains(" not ") || all.contains("never ")) return GENERIC;
        if (TRANSIT_WORDS.matcher(all).find()) return TRANSIT;
        if (KEY_WORDS.matcher(all).find()) return KEY;
        if (REFUND_WORDS.matcher(all).find()) return REFUNDED;
        if (RECEIVED_WORDS.matcher(all).find()) return RECEIVED;
        if (DONE_WORDS.matcher(all).find()) return TAP.matcher(all).find() ? CONTACTLESS : DONE;
        return GENERIC;
    }
}
