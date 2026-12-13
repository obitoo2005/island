package dev.island.events;

import java.util.Arrays;
import dev.island.AlertStyle;
import dev.island.PrivacySchedule;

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
        checkStatus();
        assert MediaOptions.lingerMillis(0) == 0 && MediaOptions.lingerMillis(3) == 180000;
        assert MediaOptions.lingerMillis(6) == 1800000;
        assert MediaOptions.type("service.toggle_shuffle", "Shuffle").equals("shuffle");
        assert MediaOptions.type("service.REPEAT_MODE", "Repeat").equals("repeat");
        assert MediaOptions.type("action.LIKE", "Favorite").equals("favorite");
        assert MediaOptions.type("action.DISLIKE", "Dislike").isEmpty();
        assert MediaOptions.type("action.ADD", "Add to playlist").isEmpty();
        for (int minute = 0; minute < 1440; minute++) {
            assert PrivacySchedule.active(1320, 420, minute) == (minute >= 1320 || minute < 420);
            assert PrivacySchedule.active(420, 1320, minute) == (minute >= 420 && minute < 1320);
            assert !PrivacySchedule.active(420, 420, minute);
        }
    }

    private static void checkStatus() {
        long t = 10_000_000;
        assert LiveStatus.read("Wi-Fi hotspot active", "", true, true, false, 0, t, t).kind.equals("hotspot");
        assert LiveStatus.read("Hotspot", "", true, false, false, 0, t, t) == null;
        assert LiveStatus.read("Screen recording", "", true, true, false, 0, t, t).kind.equals("recording");
        assert LiveStatus.read("Screen recording saved", "", true, true, false, 0, t, t) == null;
        assert LiveStatus.read("Earbuds", "Battery 76%", true, false, false, 0, t, t).compact.equals("76%");
        assert LiveStatus.read("Headset", "Battery 176%", false, false, false, 0, t, t) == null;
        assert LiveStatus.read("Cricket", "144/4 after 16 overs", false, false, false, 0, t, t).compact.equals("144/4");
        assert LiveStatus.read("Flight AB12", "Boarding at gate C", false, false, false, 0, t, t).kind.equals("travel");
        assert LiveStatus.read("Train 2", "Platform 4", false, false, false, 0, t, t).kind.equals("travel");
        assert LiveStatus.read("Train 2", "Platform 4", false, false, false, 0, t, t + 12_000_000) == null;
        assert LiveStatus.read("Meeting", "Starts in 10 minutes", false, false, true, 0, t, t).deadline == t + 600_000;
        assert LiveStatus.read("Meeting", "", false, false, true, t + 300_000, t, t).deadline == t + 300_000;
        assert LiveStatus.read("Meeting", "", false, false, true, t, t, t) == null;
        assert LiveStatus.read("Meeting", "", false, false, false, t + 300_000, t, t) == null;
        System.out.println("Compatible system notices, accessory battery, sports, travel and calendar events passed");
    }

    private static void journey(String title, String body, String stage, String eta) {
        Journey model = Journey.read(title, body);
        assert model != null : title;
        assert stage.equals(model.stage) : model.stage;
        assert eta.equals(model.estimate) : model.estimate;
    }
}
