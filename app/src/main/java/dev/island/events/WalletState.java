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

    private WalletState() {}

    private static Pattern words(String alternatives) {
        return Pattern.compile("(?<![\\p{L}])(?:" + alternatives + ")(?![\\p{L}])", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static final Pattern FAILED_WORDS = words(
            "failed|failure|declined|unsuccessful|not successful|was not completed|could not be completed|couldn't be completed"
            + "|rejected|reversed|cancelled|canceled|insufficient|expired|error|denied|blocked");
    private static final Pattern PENDING_WORDS = words(
            "pending|processing|in progress|on hold|being processed|awaiting|scheduled|initiated|under review|in review");
    private static final Pattern ACTION_WORDS = words(
            "approve|confirm|verify|authori[sz]e|action required|action needed|tap to (?:pay|review|continue)|enter|requested|request from"
            + "|requests|wants to|asked you|collect request|pay now");
    private static final Pattern REFUND_WORDS = words("refund|refunded|refund processed|money back");
    private static final Pattern RECEIVED_WORDS = words(
            "received|you got|you've got|you have received|credited|deposited|added to your|money in|incoming");
    private static final Pattern DONE_WORDS = words(
            "payment successful|paid successfully|payment complete|payment completed|transaction successful|successfully paid"
            + "|sent successfully|transfer complete|transfer completed|you paid|you sent|money sent|paid to|payment sent"
            + "|payment of .{1,24} (?:to .{1,40} )?(?:was|is) successful|successful");

    /** Classifies a payment app's notification text. Order matters: doubt always wins over success. */
    public static int classify(String title, String text, boolean ongoing) {
        String all = ((title == null ? "" : title) + " \n " + (text == null ? "" : text)).toLowerCase(Locale.ROOT);
        if (all.isBlank()) return GENERIC;
        if (FAILED_WORDS.matcher(all).find()) return FAILED;
        if (ongoing || PENDING_WORDS.matcher(all).find()) return PENDING;
        if (ACTION_WORDS.matcher(all).find()) return ACTION;
        if (REFUND_WORDS.matcher(all).find()) return REFUNDED;
        if (RECEIVED_WORDS.matcher(all).find()) return RECEIVED;
        if (DONE_WORDS.matcher(all).find()) return DONE;
        return GENERIC;
    }
}
