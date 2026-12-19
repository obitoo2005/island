package dev.island.advanced;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads one line of the system log and says whether the lock screen just accepted a face or a
 * fingerprint. Only lines from the system server, under the biometric services' own tags, that
 * report a successful match for the lock screen count. Everything else, including a match for
 * an app's own fingerprint prompt, is ignored and dropped at once. The caller keeps nothing but
 * the method and the time; no log text leaves this class.
 *
 * <p>This is a signal, not proof of an unlock. The island still waits for Android's own
 * USER_PRESENT broadcast before it shows anything, and falls back to the generic unlock motif
 * when no signal arrived in time.
 */
public final class UnlockSignals {
    public static final int NONE = 0;
    /** The same values as the island's face and fingerprint symbols. */
    public static final int FACE = 24;
    public static final int FINGERPRINT = 25;

    /** The tags whose lines are read. The reader asks the log for these and nothing else. */
    public static final String[] TAGS = {"Biometrics/AuthenticationClient", "FaceService", "FingerprintService"};

    private static final Pattern LINE = Pattern.compile(
            "^\\s*(\\d{1,12})\\.(\\d{3})\\s+(\\d+)\\s+\\d+\\s+[VDIWEF]\\s+([^:]{1,64}?)\\s*:\\s(.*)$");
    private static final String KEYGUARD = "com.android.systemui";

    private UnlockSignals() {}

    /** A parsed signal: the method and the wall-clock time the log gives for it. */
    public static final class Signal {
        public final int method;
        public final long wallTime;

        Signal(int method, long wallTime) {
            this.method = method;
            this.wallTime = wallTime;
        }
    }

    /**
     * Parses a line in logcat's {@code -v epoch} form. Returns null unless the line is a
     * successful lock screen match from {@code systemServer}, logged no earlier than {@code since}.
     */
    public static Signal parse(String line, int systemServer, long since) {
        if (line == null || line.length() > 2048 || systemServer <= 0) return null;
        Matcher m = LINE.matcher(line);
        if (!m.matches()) return null;
        int pid;
        long wall;
        try {
            pid = Integer.parseInt(m.group(3));
            wall = Long.parseLong(m.group(1)) * 1000L + Integer.parseInt(m.group(2));
        } catch (NumberFormatException overflow) {
            return null;
        }
        if (pid != systemServer || wall < since) return null;
        String tag = m.group(4).trim();
        String message = m.group(5);
        if (!message.startsWith("onAuthenticated(true)")) return null;
        // Only the lock screen counts. An app's own biometric prompt has another owner or isBP true.
        if (!message.contains("Owner: " + KEYGUARD + ",") && !message.endsWith("Owner: " + KEYGUARD)) return null;
        if (message.contains("isBP: true")) return null;
        int method = method(tag, message);
        return method == NONE ? null : new Signal(method, wall);
    }

    private static int method(String tag, String message) {
        boolean face, fingerprint;
        switch (tag) {
            case "FaceService":
                return FACE;
            case "FingerprintService":
                return FINGERPRINT;
            case "Biometrics/AuthenticationClient":
                face = message.contains(".sensors.face.") || message.contains("FaceAuthenticationClient");
                fingerprint = message.contains(".sensors.fingerprint.")
                        || message.contains("FingerprintAuthenticationClient");
                // A line that names both, or neither, cannot tell the method, so it falls back.
                if (face == fingerprint) return NONE;
                return face ? FACE : FINGERPRINT;
            default:
                return NONE;
        }
    }

    /** The fixed logcat command. Nothing else is ever run, and no part of it comes from input. */
    public static String[] command(long sinceWall) {
        long seconds = Math.max(0L, sinceWall) / 1000L;
        long millis = Math.max(0L, sinceWall) % 1000L;
        String since = seconds + "." + (millis < 10 ? "00" : millis < 100 ? "0" : "") + millis;
        String[] base = {"/system/bin/logcat", "-v", "epoch", "-b", "system", "-b", "main", "-T", since};
        String[] out = new String[base.length + TAGS.length + 1];
        System.arraycopy(base, 0, out, 0, base.length);
        for (int i = 0; i < TAGS.length; i++) out[base.length + i] = TAGS[i] + ":V";
        out[out.length - 1] = "*:S";
        return out;
    }
}
