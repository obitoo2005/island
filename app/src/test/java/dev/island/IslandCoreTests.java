package dev.island;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import dev.island.events.Durations;
import dev.island.events.NotificationRemoval;
import dev.island.events.SemanticExtractor;
import dev.island.ui.CutoutGeometry;
import dev.island.ui.IslandItem;
import dev.island.ui.IslandStateController;
import dev.island.ui.Spring;
import dev.island.ui.TorchLevel;

/**
 * Pure JVM test suite covering physics springs, notification duration/semantic extraction,
 * cutout geometry & calibration, and the Dynamic Island priority/lifecycle state controller.
 */
public final class IslandCoreTests {
    private static int passed;

    public static void main(String[] args) {
        testSpringExpansionAndCollapse();
        testSpringRetargetKeepsVelocity();
        testDurationsParsing();
        testSemanticExtractor();
        testCutoutGeometryCenteredAndOffCenter();
        testCutoutGeometryCalibrationAndFoldable();
        testStateControllerPriorityAndAutoExpandCall();
        testStateControllerEightHourEviction();
        testStateControllerSingleMuteAndMultiCycle();
        testStateControllerTransientInterruptAndRestore();
        testItemProgressSegmentsPointsAndMatching();
        testTorchLevelMath();
        testNotificationRemovalReasons();
        testFlashlightItem();
        System.out.println("PASS: " + passed + " assertions verified.");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError("Assertion failed: " + message);
        }
        passed++;
    }

    private static void testSpringExpansionAndCollapse() {
        Spring expand = new Spring(100f, 0.2f);
        expand.configureStiffness(380f, 0.72f);
        expand.target = 360f;
        float maxSeen = 100f;
        int frames = 0;
        while (expand.step(1.0 / 120.0) && frames < 200) {
            maxSeen = Math.max(maxSeen, expand.value);
            frames++;
        }
        check(!expand.moving(), "expansion spring must settle within 200 frames at 120Hz");
        check(expand.value == 360f, "expansion spring must settle exactly on target");
        check(maxSeen > 360f, "expansion damping 0.72 should exhibit subtle organic overshoot");
        check(frames >= 25 && frames <= 75, "expansion settle frames (" + frames + ") in 200-625ms range");

        Spring collapse = new Spring(360f, 0.2f);
        collapse.configureStiffness(480f, 0.85f);
        collapse.target = 100f;
        int collapseFrames = 0;
        while (collapse.step(1.0 / 120.0) && collapseFrames < 200) {
            collapseFrames++;
        }
        check(!collapse.moving() && collapse.value == 100f, "collapse spring must settle on target");
        check(collapseFrames < frames, "collapse (stiffness 480, 0.85) settles faster than expand");
    }

    private static void testSpringRetargetKeepsVelocity() {
        Spring s = new Spring(0f, 0.1f);
        s.configureStiffness(380f, 0.72f);
        s.target = 200f;
        for (int i = 0; i < 6; i++) {
            s.step(1.0 / 120.0);
        }
        float midVel = s.velocity;
        check(midVel > 100f, "mid-flight spring should have positive velocity");
        s.target = 50f;
        check(s.velocity == midVel, "retargeting spring target must preserve current velocity");
    }

    private static void testDurationsParsing() {
        check(Durations.parse("3 minutes 16 seconds") == 196_000L, "3m16s duration");
        check(Durations.parse("1 hour 2 min") == 3_720_000L, "1h2m duration");
        check(Durations.parse("04:12 remaining") == 252_000L, "mm:ss duration");
        check(Durations.parse("Alarm 7:00 AM") == -1L, "alarm time must not parse as countdown");
        check(Durations.parse("Timer paused 03:00") == -1L, "paused timer must return -1");
    }

    private static void testSemanticExtractor() {
        check("4 min".equals(SemanticExtractor.extractBadge("Uber", "Arriving in 4 min", "")), "ETA min");
        check("1h 12m".equals(SemanticExtractor.extractBadge("Navigation", "1h 12m left", "")), "ETA h m");
        check("68%".equals(SemanticExtractor.extractBadge("Download", "68% complete", "")), "percentage badge");
        check("0.3 mi".equals(SemanticExtractor.extractBadge("Maps", "Turn right in 0.3 mi", "")), "distance badge");
        check("2-1".equals(SemanticExtractor.extractBadge("Match", "Arsenal 2 - 1 Chelsea", "")), "score badge");
        check(SemanticExtractor.extractPercent("Syncing", "Progress 42%", "") == 42, "extractPercent 42");
        check(SemanticExtractor.extractPercent("Syncing", "Almost done", "") == -1, "extractPercent missing");
    }

    private static void testCutoutGeometryCenteredAndOffCenter() {
        CutoutGeometry.RectBox centerCutout = new CutoutGeometry.RectBox(510, 20, 570, 80);
        var centerMetrics = CutoutGeometry.compute(1080, 2400, 90, 3f, centerCutout, null);
        check(centerMetrics.hasCutout, "centered cutout detected");
        check(Math.abs(centerMetrics.cx - 540f) < 0.5f, "centered on cutout cx=540");
        check(centerMetrics.idleW > centerCutout.width(), "idle pill wraps cutout");
        check(centerMetrics.expandedW < 1080f, "expanded width respects screen margins");

        // Off-center corner punch hole on the left (e.g., x=[40..100])
        CutoutGeometry.RectBox cornerCutout = new CutoutGeometry.RectBox(40, 20, 100, 80);
        var cornerMetrics = CutoutGeometry.compute(1080, 2400, 90, 3f, cornerCutout, null);
        check(cornerMetrics.cx < 200f, "compact pill hugs corner cutout cx");
        check(cornerMetrics.expandedCx - cornerMetrics.expandedW / 2f >= 15f,
                "expanded card clamps inside left screen margin even for corner punch hole");
    }

    private static void testCutoutGeometryCalibrationAndFoldable() {
        CutoutGeometry.RectBox hole = new CutoutGeometry.RectBox(510, 20, 570, 80);
        CutoutGeometry.Calibration cal = new CutoutGeometry.Calibration(12f, 4f, 20f, 6f);
        var base = CutoutGeometry.compute(1080, 2400, 90, 3f, hole, null);
        var adjusted = CutoutGeometry.compute(1080, 2400, 90, 3f, hole, cal);
        check(Math.abs((adjusted.cx - base.cx) - 36f) < 0.1f, "X calibration shifts by 12dp * 3");
        check(Math.abs((adjusted.top - base.top) - 12f) < 0.1f, "Y calibration shifts by 4dp * 3");
        check(Math.abs((adjusted.idleW - base.idleW) - 60f) < 0.1f, "width calibration adds 20dp * 3");
        check(Math.abs((adjusted.expandedRadius - base.expandedRadius) - 18f) < 0.1f,
                "radius calibration adds 6dp * 3");

        // Unfolded foldable (2200x1800): expanded width capped reasonably, not 2200px wide.
        var foldable = CutoutGeometry.compute(2200, 1800, 80, 3f, null, null);
        check(foldable.expandedW <= 404f * 3f + 0.5f, "foldable expanded width capped cleanly");

        // Fallback top cutout selection when getBoundingRectTop is empty.
        CutoutGeometry.RectBox fallback = CutoutGeometry.selectTopCutout(null,
                Arrays.asList(new CutoutGeometry.RectBox(0, 1000, 20, 1100), hole), 1080, 90);
        check(fallback == hole, "selects top cutout from getBoundingRects list");

        // Landscape rotation: a tall side-edge cutout must not be mistaken for a top cutout,
        // otherwise the computed island height would span the whole display.
        CutoutGeometry.RectBox landscapeEdge = new CutoutGeometry.RectBox(0, 0, 90, 1080);
        check(CutoutGeometry.selectTopCutout(null, Arrays.asList(landscapeEdge), 2400, 90) == null,
                "landscape side cutout is rejected as a top anchor");
        check(CutoutGeometry.selectTopCutout(landscapeEdge, null, 2400, 90) == null,
                "tall getBoundingRectTop landscape rect is rejected too");
    }

    private static void testStateControllerPriorityAndAutoExpandCall() {
        IslandStateController ctrl = new IslandStateController();
        IslandItem media = new IslandItem.Builder("m1", IslandItem.MEDIA)
                .title("Song").media(true, 1000L, 100L, 100L, 1f).build();
        IslandItem timer = new IslandItem.Builder("t1", IslandItem.TIMER)
                .title("Tea").firstSeen(1_000L).build();
        IslandItem incomingCall = new IslandItem.Builder("c1", IslandItem.CALL)
                .title("Alex").incoming(true).firstSeen(2_000L).build();

        var res = ctrl.update(Arrays.asList(media, timer, incomingCall), 3_000L);
        check("c1".equals(res.primary.id), "incoming call takes primary priority over timer and media");
        check(res.expanded && res.autoExpanded, "incoming call auto-expands");
        check("t1".equals(res.secondary.id), "timer becomes secondary bubble");

        // Call answered -> transitions to active ongoing call (incoming=false) and collapses back!
        IslandItem activeCall = new IslandItem.Builder("c1", IslandItem.CALL)
                .title("Alex").incoming(false).firstSeen(2_000L).build();
        res = ctrl.update(Arrays.asList(media, timer, activeCall), 5_000L);
        check("c1".equals(res.primary.id), "active call stays primary");
        check(!res.expanded, "answered call collapses from incoming auto-expand to compact");
    }

    private static void testStateControllerEightHourEviction() {
        IslandStateController ctrl = new IslandStateController();
        long start = 10_000L;
        IslandItem oldTimer = new IslandItem.Builder("t-old", IslandItem.TIMER)
                .title("Old timer").firstSeen(start).build();
        IslandItem freshTimer = new IslandItem.Builder("t-new", IslandItem.TIMER)
                .title("Fresh timer").firstSeen(start + 1_000_000L).build();
        IslandItem media = new IslandItem.Builder("m1", IslandItem.MEDIA)
                .title("Music").firstSeen(start).build();

        long after8Hours = start + IslandStateController.MAX_LIVE_AGE_MS;
        var res = ctrl.update(Arrays.asList(oldTimer, freshTimer, media), after8Hours);
        check(res.visibleItems.size() == 2, "8h old non-media activity evicted; fresh timer and media stay");
        check("t-new".equals(res.primary.id), "fresh timer remains primary");
    }

    private static void testStateControllerSingleMuteAndMultiCycle() {
        IslandStateController ctrl = new IslandStateController();
        IslandItem a = new IslandItem.Builder("a", IslandItem.TIMER).title("Timer A").firstSeen(100L).build();
        IslandItem b = new IslandItem.Builder("b", IslandItem.PROGRESS).title("Download B").progress(20, false)
                .firstSeen(100L).build();
        IslandItem c = new IslandItem.Builder("c", IslandItem.MEDIA).title("Track C").build();

        var res = ctrl.update(Arrays.asList(a, b, c), 200L);
        check("a".equals(res.primary.id), "initial primary is a");
        check(ctrl.cycle(1), "cycle forward succeeds with 3 items");
        res = ctrl.update(Arrays.asList(a, b, c), 210L);
        check("b".equals(res.primary.id), "cycle +1 moves to b");
        check(ctrl.cycle(1), "cycle forward to c");
        res = ctrl.update(Arrays.asList(a, b, c), 220L);
        check("c".equals(res.primary.id), "cycle +1 moves to c");
        check(ctrl.cycle(1), "cycle wraps around to a");
        res = ctrl.update(Arrays.asList(a, b, c), 230L);
        check("a".equals(res.primary.id), "wrapped back to a");

        // Single-item mute hides item until signature changes or item leaves.
        ctrl.update(Collections.singletonList(b), 300L);
        ctrl.mute(b);
        res = ctrl.update(Collections.singletonList(b), 310L);
        check(res.visibleItems.isEmpty(), "muted single item is hidden while signature unchanged");

        IslandItem bUpdated = new IslandItem.Builder("b", IslandItem.PROGRESS).title("Download B")
                .progress(50, false).firstSeen(100L).build();
        res = ctrl.update(Collections.singletonList(bUpdated), 400L);
        check(res.visibleItems.size() == 1 && "b".equals(res.primary.id),
                "muted item resurfaces automatically when content updates");
    }

    private static void testStateControllerTransientInterruptAndRestore() {
        IslandStateController ctrl = new IslandStateController();
        IslandItem media = new IslandItem.Builder("m1", IslandItem.MEDIA)
                .title("Track").media(true, 1000L, 100L, 100L, 1f).build();
        IslandItem charging = new IslandItem.Builder("charging", IslandItem.CHARGING)
                .title("Charging").subtitle("82%").level(82).build();

        var res = ctrl.update(Collections.singletonList(media), 100L);
        check("m1".equals(res.primary.id), "media starts as primary");

        // Transient system alert pops to primary while media moves to secondary bubble.
        res = ctrl.update(Arrays.asList(media, charging), 200L);
        check("charging".equals(res.primary.id), "transient charging alert takes temporary focus over media");
        check(res.secondary != null && "m1".equals(res.secondary.id), "media moves to secondary bubble");

        // Once transient alert auto-evicts, focus restores to media cleanly.
        res = ctrl.update(Collections.singletonList(media), 2_400L);
        check("m1".equals(res.primary.id), "focus returns to media after transient alert expires");
        check(res.secondary == null, "secondary clears after transient alert expires");

        // Transient alert must NOT interrupt an active ongoing call (PRIORITY_HIGH).
        IslandItem call = new IslandItem.Builder("c1", IslandItem.CALL)
                .title("Alex").incoming(false).firstSeen(2_500L).build();
        IslandItem ringer = new IslandItem.Builder("ringer:1", IslandItem.RINGER)
                .title("Vibrate").level(1).build();
        ctrl.update(Collections.singletonList(call), 2_600L);
        res = ctrl.update(Arrays.asList(call, ringer), 2_700L);
        check("c1".equals(res.primary.id), "active call retains primary focus over transient ringer alert");
    }

    private static void testItemProgressSegmentsPointsAndMatching() {
        IslandItem first = new IslandItem.Builder("delivery:1", IslandItem.PROGRESS)
                .title("Arriving in 4 min")
                .subtitle("Courier nearby")
                .badge("4 min")
                .progress(65, false)
                .segment(50, 0xff30d158)
                .segment(50, 0xff0a84ff)
                .point(50, 0xff30d158)
                .build();
        IslandItem same = new IslandItem.Builder("delivery:1", IslandItem.PROGRESS)
                .title("Arriving in 4 min")
                .subtitle("Courier nearby")
                .badge("4 min")
                .progress(65, false)
                .segment(50, 0xff30d158)
                .segment(50, 0xff0a84ff)
                .point(50, 0xff30d158)
                .build();
        IslandItem changedPoint = new IslandItem.Builder("delivery:1", IslandItem.PROGRESS)
                .title("Arriving in 4 min")
                .subtitle("Courier nearby")
                .badge("4 min")
                .progress(65, false)
                .segment(50, 0xff30d158)
                .segment(50, 0xff0a84ff)
                .point(80, 0xff0a84ff)
                .build();

        check("4 min".equals(first.badge), "badge preserved on IslandItem");
        check(first.points.size() == 1 && first.points.get(0).position == 50, "progress point stored");
        check(first.matchesOngoingNotification(same), "identical ongoing notification matches");
        check(!first.matchesOngoingNotification(changedPoint),
                "changed ProgressPoint invalidates ongoing match");
    }

    private static void testTorchLevelMath() {
        check(TorchLevel.clamp(0, 5) == 1, "torch level clamps below minimum");
        check(TorchLevel.clamp(9, 5) == 5, "torch level clamps above maximum");
        check(TorchLevel.clamp(3, 1) == 1, "single-level torches always report level 1");
        check(TorchLevel.levelAt(0f, 5) == 1, "slider left edge maps to level 1");
        check(TorchLevel.levelAt(1f, 5) == 5, "slider right edge maps to max level");
        check(TorchLevel.levelAt(0.5f, 5) == 3, "slider midpoint rounds to level 3");
        check(Math.abs(TorchLevel.fraction(5, 5) - 1f) < 0.001f, "full strength fills the track");
        check(TorchLevel.fraction(0, 1) == 1f, "on/off torches render a full track");
    }

    private static void testNotificationRemovalReasons() {
        check(NotificationRemoval.shouldEvict(NotificationRemoval.REASON_CANCEL),
                "swipe cancel evicts the island activity");
        check(NotificationRemoval.shouldEvict(NotificationRemoval.REASON_CANCEL_ALL),
                "clear-all evicts the island activity");
        check(NotificationRemoval.shouldEvict(NotificationRemoval.REASON_APP_CANCEL),
                "app cancel evicts the island activity");
        check(NotificationRemoval.shouldEvict(NotificationRemoval.REASON_TIMEOUT),
                "timeout evicts the island activity");
        check(!NotificationRemoval.shouldEvict(1), "click reason keeps the live activity card");
        check(!NotificationRemoval.shouldEvict(4), "error reason keeps the live activity card");
        check(!NotificationRemoval.shouldEvict(9), "app cancel-all is outside the four eviction reasons");
    }

    private static void testFlashlightItem() {
        IslandItem torch = new IslandItem.Builder("flashlight", IslandItem.FLASHLIGHT)
                .torch(true, 6, 10, (level, commit) -> { })
                .build();
        check(torch.torchOn, "flashlight item records torch-on state");
        check(torch.torchLevel == 6 && torch.torchMaxLevel == 10, "flashlight item keeps strength range");
        check(torch.relevanceScore == IslandItem.PRIORITY_MEDIA + 50,
                "flashlight outranks media so its slider is immediately reachable");
        check(!torch.isTransient(), "flashlight persists while the hardware torch is on");
        IslandItem brighter = new IslandItem.Builder("flashlight", IslandItem.FLASHLIGHT)
                .torch(true, 8, 10, (level, commit) -> { })
                .build();
        check(!torch.contentSignature.equals(brighter.contentSignature),
                "torch strength changes invalidate the island card signature");
    }
}
