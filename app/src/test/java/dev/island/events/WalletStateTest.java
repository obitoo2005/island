package dev.island.events;

/** Checks that payment states are read conservatively. Run by scripts/test-core.sh. */
public final class WalletStateTest {
    private static int checks;

    private static void is(int expected, String title, String text, boolean ongoing) {
        checks++;
        int got = WalletState.classify(title, text, ongoing);
        if (got != expected) throw new AssertionError(title + " / " + text + ": expected " + expected + ", got " + got);
    }

    public static void main(String[] args) {
        is(WalletState.DONE, "Payment successful", "You paid ••• to Coffee Corner", false);
        is(WalletState.DONE, "Google Pay", "You sent ••• to Sam", false);
        is(WalletState.DONE, "Transfer complete", "", false);
        is(WalletState.FAILED, "Payment failed", "Your payment of ••• to Store couldn't be completed", false);
        is(WalletState.FAILED, "Payment declined", "Insufficient funds", false);
        is(WalletState.FAILED, "Payment successful?", "No, it was declined", false);
        is(WalletState.PROCESSING, "Payment processing", "We'll let you know", false);
        is(WalletState.PENDING, "Wallet", "Sending •••", true);
        is(WalletState.PENDING, "Payment successful", "Settlement pending", false);
        is(WalletState.ACTION, "Approve payment", "Open the app to confirm", false);
        is(WalletState.ACTION, "Sam requests •••", "", false);
        is(WalletState.ACTION, "Verify it's you", "", false);
        is(WalletState.RECEIVED, "You received •••", "from Sam", false);
        is(WalletState.RECEIVED, "Money in", "••• credited to your account", false);
        is(WalletState.REFUNDED, "Refund processed", "••• is on its way back", false);
        is(WalletState.GENERIC, "Wallet", "Your card is ready to use", false);
        is(WalletState.GENERIC, "", "", false);
        is(WalletState.GENERIC, null, null, false);
        is(WalletState.GENERIC, "Unsuccessfulness report", "", false);
        is(WalletState.FAILED, "Unsuccessful", "", false);
        is(WalletState.GENERIC, "You sent an invitation", "", false);
        is(WalletState.GENERIC, "You sent a message", "", false);
        is(WalletState.GENERIC, "Login successful", "", false);
        is(WalletState.GENERIC, "Offer", "You received a coupon", false);
        is(WalletState.GENERIC, "NFC enabled", "", false);
        is(WalletState.GENERIC, "Payment successful?", "", false);
        is(WalletState.GENERIC, "Successful", "Device added", false);
        is(WalletState.FAILED, "Transfer not completed", "Payment successful", false);
        is(WalletState.CANCELLED, "Payment cancelled", "You paid", false);
        is(WalletState.OPEN, "Wallet opened", "", false);
        is(WalletState.READY, "Ready to pay", "", true);
        is(WalletState.KEY, "Digital key added", "", false);
        is(WalletState.TRANSIT, "Fare deducted", "", false);
        is(WalletState.CONTACTLESS, "Contactless payment successful", "", false);
        is(WalletState.RECEIVED, "رقم موصول", "", false);
        is(WalletState.FAILED, "ادائیگی ناکام", "", false);
        is(WalletState.DONE, "ادائیگی کامیاب", "", false);
        is(WalletState.PENDING, "Payment processing", "Settlement pending", true);
        for (String pkg : new String[]{"com.sadapay.app", "com.nayapay.app", "com.hbl.android.hblmobilebanking"}) {
            if (!Redaction.paymentApp(pkg) || Redaction.paymentApp(pkg + ".fake")) throw new AssertionError(pkg);
        }
        if (!"•••".equals(Redaction.amounts("pkr 2,500"))) throw new AssertionError("lowercase PKR");
        System.out.println(checks + " wallet state checks passed");
    }
}
