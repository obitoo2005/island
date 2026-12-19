package dev.island.events;

/** Plain Java checks for hiding amounts, codes and card numbers. */
public final class RedactionTest {
    private static int checks;

    private static void same(String expected, String actual, String what) {
        checks++;
        if (!expected.equals(actual)) throw new AssertionError(what + ": expected <" + expected + "> but was <" + actual + ">");
    }

    private static void yes(boolean value, String what) {
        checks++;
        if (!value) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        String m = Redaction.MASK;
        same("You paid " + m + " to Ali", Redaction.amounts("You paid $12.50 to Ali"), "dollar amount");
        same("Received " + m + " from Sara", Redaction.amounts("Received Rs. 1,500 from Sara"), "rupees");
        same("Sent " + m, Redaction.amounts("Sent PKR 25,000"), "currency code");
        same("Payment of " + m + " received", Redaction.amounts("Payment of 40 EUR received"), "code after");
        same("Balance " + m, Redaction.amounts("Balance €3"), "single digit");
        same("Refund " + m + " issued", Redaction.amounts("Refund -$4.99 issued"), "negative");
        same("Coffee at 9 with 2 friends", Redaction.amounts("Coffee at 9 with 2 friends"), "plain numbers stay");
        same("RSVP for 3 guests", Redaction.amounts("RSVP for 3 guests"), "words with currency letters stay");
        same("Sent " + m + " 2 days ago", Redaction.amounts("Sent PKR 25,000 2 days ago"), "next number stays");
        same("Paid " + m + " today", Redaction.amounts("Paid 1 234,50 € today"), "space thousands");
        same("", Redaction.amounts(""), "empty");
        yes(Redaction.amounts(null) == null, "null");

        same("OTP:" + m, Redaction.codes("OTP:123456"), "colon is not a clock");
        same("CVV " + m, Redaction.codes("CVV 123"), "short code");
        same("کوڈ " + m, Redaction.codes("کوڈ ۱۲۳۴۵۶"), "Urdu code");
        same("Sent " + m, Redaction.amounts("Sent ۲٬۵۰۰ روپے"), "Urdu amount");
        yes(Redaction.protectedMessage("Verification code", "123456"), "split fields");
        same("Your code is " + m, Redaction.codes("Your code is 482913"), "otp");
        same("OTP " + m + " for login", Redaction.codes("OTP 123-456 for login"), "split otp");
        same("Use " + m + " to verify", Redaction.codes("Use 7731 to verify"), "four digits");
        same("Meet at 10:30, room 4512", Redaction.codes("Meet at 10:30, room 4512"), "no code words");
        same("Card " + m + " charged", Redaction.codes("Card 4111 1111 1111 1111 charged"), "card number");
        same("Card " + m, Redaction.codes("Card 4111-1111-1111-1111"), "card with dashes");
        same("Your code expires at 12:45", Redaction.codes("Your code expires at 12:45"), "time stays");
        same("Card ending 1234", Redaction.codes("Card ending 1234"), "last four stay without a code word");
        same("Pinned message", Redaction.codes("Pinned message"), "pinned is not pin");

        yes(Redaction.paymentApp("com.google.android.apps.walletnfcrel"), "wallet");
        yes(!Redaction.paymentApp("com.whatsapp"), "chat app");
        yes(!Redaction.paymentApp(null), "null package");
        yes(Redaction.transfer("com.android.bluetooth", null), "bluetooth");
        yes(Redaction.transfer("com.google.android.gms", "nearby_sharing_progress"), "quick share");
        yes(!Redaction.transfer("com.google.android.gms", "updates"), "other play services progress");
        yes(!Redaction.transfer("com.example", "nearby_sharing"), "other app");

        // Every digit sequence of a card length is hidden, whatever the spacing.
        StringBuilder digits = new StringBuilder();
        for (int length = 13; length <= 19; length++) {
            digits.setLength(0);
            for (int i = 0; i < length; i++) {
                if (i > 0 && i % 4 == 0) digits.append(i % 8 == 0 ? ' ' : '-');
                digits.append((char) ('0' + (i * 7 + length) % 10));
            }
            String out = Redaction.codes("Number " + digits);
            yes(!out.matches(".*\\d{4}.*"), "card of length " + length + " hidden: " + out);
        }
        // Amounts in every listed form are hidden and no digit is left behind.
        String[] forms = {"$%s", "€ %s", "£%s", "₹%s", "₨ %s", "Rs.%s", "Rs %s", "PKR%s", "%s USD", "%s€", "AED %s"};
        String[] values = {"1", "12", "1,234", "1,234.56", "0.99", "10.000,50", "250000"};
        for (String form : forms) {
            for (String value : values) {
                String out = Redaction.amounts("Paid " + String.format(form, value) + " today");
                yes(!out.matches(".*\\d.*"), "amount hidden: " + out);
                yes(out.startsWith("Paid ") && out.endsWith(" today"), "words kept: " + out);
            }
        }
        System.out.println(checks + " redaction checks passed");
    }
}
