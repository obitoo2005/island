package dev.island.events;

import java.util.Arrays;
import dev.island.AlertStyle;
import dev.island.PrivacySchedule;

public final class FeatureTest {
    public static void main(String[] args) {
        for(String sample:new String[]{"Downloading","Uploading","File transfer","Installation","Updating",
                "Syncing","Exporting","Rendering","Splitting","Extracting","Compressing","Backup","Restoring",
                "Workout","Countdown"}) assert ProgressSignal.work(sample):sample;
        assert ProgressSignal.travel("Bus 12 arrives in 6 min");
        assert ProgressSignal.travel("Flight boarding at gate 3");
        assert ProgressSignal.travel("Order out for delivery");
        assert !ProgressSignal.travel("Order number");
        assert ProgressSignal.percent(-1,100,false)==-1;
        assert ProgressSignal.percent(3,0,false)==-1;
        assert ProgressSignal.percent(100,100,true)==-1;
        assert ProgressSignal.percent(Integer.MAX_VALUE,Integer.MAX_VALUE,false)==100;
        assert ProgressSignal.percent(65,200,false)==32;
        for(String state:new String[]{"Paused","Waiting","Cancelled","Failed","Complete"})
            assert ProgressSignal.state("Transfer "+state).equals(state);
        assert ProgressSignal.test("progress","a","export, clip",1,2,"progress","a","Export Clip",true,false);
        assert !ProgressSignal.test("progress","a","export",1,2,"progress","a","Export Clip",true,true);
        assert !ProgressSignal.test("","a","",0,0,null,"b","",true,true);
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
        ReplyGuard read = new ReplyGuard("a", "test", "one", "Hi", 33);
        assert !read.claimAction("a", "test", "one", "Hi", 34, true, true);
        assert !read.claimAction("a", "test", "one", "Hi", 33, true, false);
        assert !read.claimAction("a", "test", "one", "Hi", 33, false, true);
        assert read.claimAction("a", "test", "one", "Hi", 33, true, true);
        assert !read.claimAction("a", "test", "one", "Hi", 33, true, true);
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
        checkMediaRecovery();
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

    private static void checkMediaRecovery() {
        class Service implements MediaWatch.Source {
            int subscriptions, reads, stops;
            boolean rejectRegistration = true;
            boolean rejectRead, alreadyRevoked;
            public void subscribe() {
                subscriptions++;
                if (rejectRegistration) throw new SecurityException();
            }
            public void read() {
                reads++;
                if (rejectRead) throw new SecurityException();
            }
            public void unsubscribe() {
                stops++;
                if (alreadyRevoked) throw new IllegalStateException();
            }
        }
        Service service = new Service();
        MediaWatch watch = new MediaWatch(service);
        assert watch.sync(0) == 350 && !watch.ready() && service.reads == 1;
        service.rejectRegistration = false;
        service.rejectRead = true;
        assert watch.sync(350) == 1_000 && !watch.ready();
        service.rejectRead = false;
        assert watch.sync(1_350) == -1 && watch.ready();
        assert service.subscriptions == 2 && service.reads == 3;
        assert watch.hintDelay(1_400) == 1_950 && watch.hintDelay(4_000) == 200;
        // Repeated snapshots must not register the same listener twice.
        assert watch.sync(4_500) == -1 && service.subscriptions == 2;
        service.alreadyRevoked = true;
        watch.stop();
        watch.stop();
        assert !watch.ready() && service.stops == 1;
        service.alreadyRevoked = false;
        assert watch.hintDelay(4_600) == 200;
        service.rejectRegistration = true;
        long now = 5_000;
        for (long delay : new long[]{350, 1_000, 3_000, 8_000, 20_000}) {
            assert watch.sync(now) == delay;
            now += delay;
        }
        assert watch.sync(now) == -1 && !watch.ready();
        // A later media notification can recover even after the scheduled attempts stop.
        service.rejectRegistration = false;
        assert watch.sync(now + 2_000) == -1 && watch.ready();
        service.rejectRead = true;
        assert watch.sync(now + 4_000) == 350 && !watch.ready();
        service.rejectRead = false;
        assert watch.sync(now + 4_350) == -1 && watch.ready();
        watch.stop();
        assert service.stops == 2;
        System.out.println("Media access race, bounded retry, late recovery and unsubscribe passed");
    }

    private static void checkStatus() {
        long t = 10_000_000;
        assert LiveStatus.turn("Turn right in 300 m") == 1;
        assert LiveStatus.turn("بائیں مڑیں") == -1;
        assert LiveStatus.turn("Turn left then turn right") == 0;
        assert LiveStatus.turn("Right Bank Road") == 0;
        assert LiveStatus.supported("com.discord", "Voice connected", "", true).kind.equals("voice");
        assert LiveStatus.supported("chat", "Voice connected", "", true) == null;
        assert LiveStatus.supported("com.discord", "Voice connected", "", false) == null;
        assert LiveStatus.supported("com.google.android.youtube", "You are live", "", true).kind.equals("stream");
        assert LiveStatus.supported("com.sec.android.app.shealth", "3,251 steps today", "", true).compact.equals("3,251");
        assert LiveStatus.read("USB accessory connected", "", true, true, false, 0, t, t).kind.equals("usb");
        assert LiveStatus.read("USB accessory connected", "", true, false, false, 0, t, t) == null;
        assert LiveStatus.read("System update", "Installing", true, true, false, 0, t, t).kind.equals("update");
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
