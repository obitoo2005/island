package dev.island.ui;

import java.util.Random;

/** Lock and unlock motif rules: when the padlock shows, when it opens and what can cut it short. */
public final class LockMotifTest {
    private static int checks;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        // A normal unlock: screen off with the keyguard up, wake to the padlock, then unlock.
        LockMotif m = new LockMotif();
        m.screenOff(true);
        m.observe(true, true);
        m.enterLocked(false, 1_000);
        check(m.state(true, true, 1_000) == LockMotif.LOCKED, "padlock shows on the lock screen");
        check(m.state(true, false, 1_000) == LockMotif.NONE, "padlock can be turned off");
        check(m.lockedSince(1_000) <= 1_000 - LockMotif.SETTLED, "a fresh wake shows the padlock already closed");
        check(m.userPresent(2_000, 900, true, 0), "unlock motif plays after the keyguard went away");
        check(m.state(false, true, 2_000) == LockMotif.UNLOCKING, "unlocking right away");
        check(m.state(false, true, 2_899) == LockMotif.UNLOCKING, "unlocking until the end");
        check(m.state(false, true, 2_900) == LockMotif.NONE, "motif ends after its length");
        check(m.unlockSince() == 2_000 && m.method() == 0, "generic padlock by default");

        // A phone with no lock screen: USER_PRESENT comes on every wake, but no keyguard was seen.
        LockMotif none = new LockMotif();
        none.screenOff(false);
        none.observe(true, false);
        check(!none.userPresent(5_000, 900, true, 0), "no motif without a keyguard");
        check(none.state(false, true, 5_000) == LockMotif.NONE, "nothing shows");

        // Waking within the lock delay: the keyguard never came up.
        LockMotif delay = new LockMotif();
        delay.screenOff(false);
        delay.observe(true, false);
        check(!delay.userPresent(1_000, 900, true, 0), "no motif within the lock delay");

        // Fingerprint wake and unlock: the keyguard was up when the screen went off.
        LockMotif wake = new LockMotif();
        wake.screenOff(true);
        check(wake.userPresent(1_000, 600, true, 0), "wake and unlock still plays");

        // Settings off: nothing, and the flag is spent so a later wake does not replay it.
        LockMotif off = new LockMotif();
        off.observe(true, true);
        check(!off.userPresent(1_000, 900, false, 0), "turned off");
        check(!off.userPresent(1_500, 900, true, 0), "a second present without a new keyguard does nothing");

        // Rapid lock and unlock: screen off ends any motif in flight.
        LockMotif rapid = new LockMotif();
        rapid.observe(true, true);
        rapid.userPresent(1_000, 1_400, true, 0);
        rapid.screenOff(true);
        check(rapid.state(false, true, 1_100) == LockMotif.NONE, "screen off ends the unlock motif");
        check(rapid.userPresent(1_200, 1_400, true, 0), "the next unlock plays again");
        rapid.enterLocked(true, 1_300);
        check(rapid.state(false, true, 1_300) == LockMotif.NONE, "locking again ends the unlock motif");
        check(rapid.lockedSince(1_300) == 1_300, "locking in view animates the padlock closing");

        // A call cancels the motif.
        LockMotif call = new LockMotif();
        call.observe(true, true);
        call.userPresent(1_000, 900, true, 0);
        call.cancelUnlock();
        check(call.state(false, true, 1_001) == LockMotif.NONE, "a call takes the island at once");

        // A slow keyguard may outlive even the longest motif. Start the clock only
        // when the pending USER_PRESENT can be consumed, despite duplicate snapshots.
        LockMotif cycles = new LockMotif();
        for (int i = 0; i < 100; i++) {
            long start = 10_000L * i;
            cycles.screenOff(true);
            cycles.observe(true, true);
            cycles.enterLocked(false, start);
            check(cycles.requestUnlock(), "one present event per wake");
            check(!cycles.requestUnlock(), "duplicate present while settling");
            for (int j = 0; j < 20; j++) {
                cycles.observe(true, true);
                check(!cycles.readyToUnlock(true, true), "never open under keyguard");
                check(cycles.state(true, true, start + j * 100) == LockMotif.LOCKED, "stable during redraws");
            }
            check(!cycles.readyToUnlock(false, false), "no unlock while asleep");
            check(cycles.readyToUnlock(true, false), "unlock on first safe render");
            check(cycles.userPresent(start + 2000, 900, true, LockMotif.FACE), "consume once");
            check(!cycles.readyToUnlock(true, false) && !cycles.requestUnlock(), "no re-arming");
            check(!cycles.userPresent(start + 2100, 900, true, 0), "duplicate ignored");
            check(cycles.unlockUntil() == start + 2900 && cycles.method() == LockMotif.FACE,
                    "duplicate cannot cancel, extend or replace the active motif");
        }
        cycles.observe(true, true);
        check(cycles.requestUnlock(), "next cycle arms");
        cycles.screenOff(true);
        check(!cycles.readyToUnlock(true, false), "sleep cancels pending unlock");

        // Flags can clear first. Neither a late broadcast nor a second render can replay it.
        for (int i = 0; i < 100; i++) {
            cycles.screenOff(false);
            cycles.observe(true, true);
            check(!cycles.readyToUnlock(true, true), "locked remains private");
            check(cycles.readyToUnlock(true, false), "confirmed dismissal precedes broadcast");
            check(cycles.userPresent(i * 2000L, 900, true, 0), "generic unlock without method");
            check(!cycles.requestUnlock() && !cycles.readyToUnlock(true, false), "late present consumed");
        }

        // Method reports: only fresh, known and enabled ones count.
        check(LockMotif.pickMethod(LockMotif.FACE, 1_000, 1_500, true) == LockMotif.FACE, "fresh face");
        check(LockMotif.pickMethod(LockMotif.FINGERPRINT, 1_000, 1_000 + LockMotif.FRESH, true)
                == LockMotif.FINGERPRINT, "fingerprint at the edge");
        check(LockMotif.pickMethod(LockMotif.FACE, 1_000, 1_001 + LockMotif.FRESH, true) == 0, "stale report");
        check(LockMotif.pickMethod(LockMotif.FACE, 2_000, 1_000, true) == 0, "report from the future");
        check(LockMotif.pickMethod(LockMotif.FACE, 1_000, 1_100, false) == 0, "method motif off");
        check(LockMotif.pickMethod(7, 1_000, 1_100, true) == 0, "unknown method");
        check(LockMotif.pickMethod(LockMotif.FACE, Long.MIN_VALUE, 1_100, true) == 0, "no report");

        // Random sequences never show the unlock motif while private mode is on, and never
        // show it without a keyguard seen since the last unlock.
        Random random = new Random(29);
        for (int run = 0; run < 2_000; run++) {
            LockMotif r = new LockMotif();
            boolean seen = false;
            boolean priv = false;
            long now = 0;
            for (int step = 0; step < 60; step++) {
                now += random.nextInt(800);
                switch (random.nextInt(5)) {
                    case 0: {
                        boolean guard = random.nextBoolean();
                        r.screenOff(guard);
                        seen |= guard;
                        priv = false;
                        break;
                    }
                    case 1: {
                        boolean guard = random.nextBoolean();
                        r.observe(true, guard);
                        seen |= guard;
                        if (guard && random.nextBoolean() && !priv) {
                            r.enterLocked(random.nextBoolean(), now);
                            priv = true;
                        }
                        break;
                    }
                    case 2: {
                        boolean played = r.userPresent(now, 600 + random.nextInt(900), true, 0);
                        check(played == seen, "plays exactly when a keyguard was seen");
                        seen = false;
                        priv = false;
                        break;
                    }
                    case 3:
                        r.cancelUnlock();
                        break;
                    default:
                        break;
                }
                check(r.state(true, true, now) != LockMotif.UNLOCKING, "never unlocking in private mode");
                check(r.keyguardSeen() == seen, "keyguard tracking");
            }
        }
        System.out.println(checks + " lock and unlock checks passed");
    }
}
