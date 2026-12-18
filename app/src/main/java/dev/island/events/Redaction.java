package dev.island.events;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Hides money and codes in what the island shows. It works only on the text it is given, keeps
 * nothing and sends nothing anywhere. Payment apps are known by package name only; the island
 * never guesses that a message is a payment from its wording, and it never shows a payment as
 * done unless the app itself says so in its own notification.
 */
public final class Redaction {
    /** Shows payment notifications with a card motif. On by default. */
    public static final String PAYMENTS = "event_payments";
    /** Shows amounts in payment notifications. Off by default, so amounts read as dots. */
    public static final String AMOUNTS = "payment_amounts";
    /** Hides one-time codes and card numbers in every preview. On by default. */
    public static final String CODES = "hide_codes";
    public static final String MASK = "•••";

    private Redaction() {}

    private static final Set<String> PAYMENT_APPS = Set.of(
            "com.google.android.apps.walletnfcrel",   // Google Wallet
            "com.google.android.apps.nbu.paisa.user", // Google Pay
            "com.samsung.android.spay",               // Samsung Wallet
            "com.paypal.android.p2pmobile",           // PayPal
            "com.venmo",                              // Venmo
            "com.squareup.cash",                      // Cash App
            "com.phonepe.app",                        // PhonePe
            "net.one97.paytm",                        // Paytm
            "com.revolut.revolut",                    // Revolut
            "com.transferwise.android",               // Wise
            "com.techlogix.mobilinkcustomer",         // JazzCash
            "com.sadapay.app",
            "com.nayapay.app",
            "com.hbl.android.hblmobilebanking",
            "pk.com.telenor.phoenix");                // Easypaisa

    private static final Set<String> TRANSFER_APPS = Set.of(
            "com.android.bluetooth",                  // Bluetooth file transfer
            "com.samsung.android.app.sharelive");     // Samsung Quick Share

    public static boolean paymentApp(String pkg) {
        return pkg != null && PAYMENT_APPS.contains(pkg);
    }

    /**
     * True for a file transfer's progress notification. Google Play services posts many kinds of
     * progress, so only its sharing channels count.
     */
    public static boolean transfer(String pkg, String channel) {
        if (pkg == null) return false;
        if (TRANSFER_APPS.contains(pkg)) return true;
        if (!"com.google.android.gms".equals(pkg) || channel == null) return false;
        String id = channel.toLowerCase(Locale.ROOT);
        return id.contains("nearby") && (id.contains("shar") || id.contains("transfer"));
    }

    private static final String SYMBOLS = "$€£¥₹₨₩₦₱₺₫฿₽₪₴₸";
    private static final String CODES_LIST = "USD|EUR|GBP|PKR|INR|AED|SAR|CAD|AUD|JPY|CNY|BDT|NGN|KES|TRY|BRL|MXN"
            + "|CHF|SEK|NOK|DKK|PLN|ZAR|SGD|HKD|MYR|IDR|PHP|THB|VND|RUB|UAH|QAR|KWD|OMR|BHD|EGP|Rs\\.?|Rp";
    private static final String NUMBER = "\\d{1,3}(?:[,.' \\u00a0\\u202f]\\d{3})+(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d{1,2})?";
    private static final Pattern AMOUNT = Pattern.compile(
            "[-+]?[" + SYMBOLS + "]\\s?(?:" + NUMBER + ")(?:\\s?[kKmM]\\b)?"
            + "|(?<![\\p{L}])(?:" + CODES_LIST + ")\\s?(?:" + NUMBER + ")"
            + "|(?:" + NUMBER + ")\\s?(?:[" + SYMBOLS + "]|(?:" + CODES_LIST + ")(?![\\p{L}]))", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    /** Replaces every amount of money with dots, keeping the words around it. */
    public static String amounts(String text) {
        if (text == null || text.isEmpty()) return text;
        return AMOUNT.matcher(text).replaceAll(MASK);
    }

    private static final Pattern CODE_WORDS = Pattern.compile(
            "(?i)\\b(?:otp|one[- ]time|code|passcode|pin|verification|verify|security|2fa|authenticat\\w*|"
            + "login|sign[- ]in|password|cvv|cvc)\\b");
    private static final Pattern CODE = Pattern.compile("(?<![\\d\\w])(?:\\d{3}[- ]\\d{3}|\\d{4,8})(?![\\d\\w])");
    private static final Pattern CARD = Pattern.compile("(?<!\\d)(?:\\d[ -]?){12,18}\\d(?!\\d)");

    /**
     * Hides one-time codes when the text talks about a code, and long card or account numbers
     * always. Dates, times and short numbers in ordinary messages stay as they are.
     */
    public static String codes(String text) {
        if (text == null || text.isEmpty()) return text;
        String out = CARD.matcher(text).replaceAll(MASK);
        if (!CODE_WORDS.matcher(out).find()) return out;
        Matcher m = CODE.matcher(out);
        StringBuilder b = new StringBuilder(out.length());
        int last = 0;
        while (m.find()) {
            if (looksLikeTime(out, m.start(), m.end())) continue;
            b.append(out, last, m.start()).append(MASK);
            last = m.end();
        }
        return last == 0 ? out : b.append(out, last, out.length()).toString();
    }

    /** "12:30", "2024" after a month and similar are left alone. */
    private static boolean looksLikeTime(String text, int start, int end) {
        return start > 0 && text.charAt(start - 1) == ':' || end < text.length() && text.charAt(end) == ':';
    }
}
