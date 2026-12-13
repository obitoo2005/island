package dev.island.events;

import java.util.Arrays;
import dev.island.AlertStyle;

public final class FeatureTest {
    public static void main(String[] args) {
        for (AlertStyle style : AlertStyle.values()) {
            assert !style.previews(false);
            assert AlertStyle.from(style.name()) == style;
            for (boolean smart : new boolean[]{false, true}) {
                for (boolean high : new boolean[]{false, true}) {
                    assert !AlertQueue.eligible(0, high ? 4 : 3, true, false, false, false);
                    assert !AlertQueue.eligible(3, high ? 4 : 3, false, false, false, false);
                    if (style == AlertStyle.COMPACT || style == AlertStyle.PRIVATE) assert style.compact(smart, high);
                    if (style == AlertStyle.CARD) assert !style.compact(smart, high);
                    if (style == AlertStyle.DEFAULT) assert style.compact(smart, high) == (smart && !high);
                }
            }
        }
        assert !AlertStyle.PRIVATE.previews(true) && !AlertStyle.OFF.previews(true);
        assert AlertStyle.from(null) == AlertStyle.DEFAULT;
        assert AlertStyle.from("unknown") == AlertStyle.DEFAULT;
        System.out.println("App styles, global filters and preview precedence passed");

        ReplyGuard guard = new ReplyGuard("a", "test", "one", "Hi", 33);
        assert !guard.claim("b", "test", "one", "Hi", 33, true, true, "ok");
        assert !guard.claim("a", "other", "one", "Hi", 33, true, true, "ok");
        assert !guard.claim("a", "test", "two", "Hi", 33, true, true, "ok");
        assert !guard.claim("a", "test", "one", "New", 33, true, true, "ok");
        assert !guard.claim("a", "test", "one", "Hi", 34, true, true, "ok");
        assert !guard.claim("a", "test", "one", "Hi", 33, true, false, "ok");
        assert !guard.claim("a", "test", "one", "Hi", 33, false, true, "ok");
        assert !guard.claim("a", "test", "one", "Hi", 33, true, true, "    ");
        assert !guard.claim("a", "test", "one", "Hi", 33, true, true, "x".repeat(1001));
        assert guard.claim("a", "test", "one", "Hi", 33, true, true, "ok");
        assert !guard.claim("a", "test", "one", "Hi", 33, true, true, "ok");
        System.out.println("Stale reply, changed recipient, privacy, validation and double-send checks passed");

        journey("Preparing your order", "Expected in 15–20 minutes", "Preparing", "15–20 min");
        journey("Order confirmed", "Your food is being prepared", "Preparing", "");
        journey("Food delivery", "Out for delivery", "On the way", "");
        journey("Your driver is arriving", "3 min away", "Arriving", "3 min");
        journey("Your driver is here", "Pick up next to the entrance", "Arrived", "");
        journey("Your driver is here in 2 minutes", "", "Arriving", "2 min");
        journey("Your package is arriving by 3 PM", "", "Arriving", "3 PM");
        journey("Order on the way", "Last updated at 12:30. ETA 12:45", "On the way", "12:45");
        journey("Ride in progress", "ETA 15:19", "In transit", "15:19");
        journey("Order ready for pickup", "Shop closes 10:30", "Ready", "");
        journey("Your parcel is in transit", "Posted at 7:10 AM", "On the way", "");
        for (String text : new String[]{"Order delivered", "Your driver cancelled the trip", "Trip completed",
                "Order is on the way. Delivery failed", "Driver update installed", "Package downloaded",
                "New driver update is here", "Driver software is here", "Your graphics driver has arrived",
                "Preparing slides", "Food delivery deals", "Ride receipt", "Countdown 00:30"}) {
            assert Journey.read(text, "") == null : text;
        }
        assert Arrays.equals(Journey.milestones(200, new int[]{0, 25, 100, 200, 501},
                new int[]{50, 50, 100}), new int[]{13, 25, 50});
        assert Journey.milestones(0, new int[]{22}, new int[]{2}).length == 0;
        assert Journey.milestones(Integer.MAX_VALUE, new int[]{-1, 0},
                new int[]{Integer.MAX_VALUE, Integer.MAX_VALUE}).length == 0;
        assert Journey.milestones(100, new int[]{1,2,3,4,5,6,7,8,9,10,11}, new int[0]).length == 0;
        System.out.println("Delivery and ride stages, ETA extraction and native progress milestones passed");
    }

    private static void journey(String title, String body, String stage, String eta) {
        Journey model = Journey.read(title, body);
        assert model != null : title;
        assert stage.equals(model.stage) : model.stage;
        assert eta.equals(model.estimate) : model.estimate;
    }
}
