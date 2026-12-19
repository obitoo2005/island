package dev.island.advanced;

/** Plain Java checks for the lock screen biometric signal parser. */
public final class UnlockSignalsTest {
    private static int checks;

    private static void yes(boolean value, String what) {
        checks++;
        if (!value) throw new AssertionError(what);
    }

    private static String line(long wall, int pid, String tag, String message) {
        return String.format("%11d.%03d  %5d  %5d V %s: %s", wall / 1000, wall % 1000, pid, pid + 7, tag, message);
    }

    public static void main(String[] args) {
        int server = 1234;
        long t = 1_766_000_000_123L;
        String keyguardFace = "onAuthenticated(true), ID:1, Owner: com.android.systemui, isBP: false, listener: x,"
                + " requireConfirmation: false, user: 0, clientMonitor: {[52] com.android.server.biometrics.sensors"
                + ".face.aidl.FaceAuthenticationClient, proto=3, owner=com.android.systemui, cookie=0, requestId=9, userId=0}";
        String keyguardPrint = keyguardFace.replace(".face.aidl.FaceAuthenticationClient",
                ".fingerprint.aidl.FingerprintAuthenticationClient");

        UnlockSignals.Signal s = UnlockSignals.parse(line(t, server, "Biometrics/AuthenticationClient", keyguardFace), server, t - 1);
        yes(s != null && s.method == UnlockSignals.FACE && s.wallTime == t, "face on Android 12+");
        s = UnlockSignals.parse(line(t, server, "Biometrics/AuthenticationClient", keyguardPrint), server, t);
        yes(s != null && s.method == UnlockSignals.FINGERPRINT, "fingerprint on Android 12+");
        String legacy = "onAuthenticated(true), ID:1, Owner: com.android.systemui, isBP: false, listener: x, requireConfirmation: false, user: 0";
        s = UnlockSignals.parse(line(t, server, "FingerprintService", legacy), server, t);
        yes(s != null && s.method == UnlockSignals.FINGERPRINT, "fingerprint on Android 10 and 11");
        s = UnlockSignals.parse(line(t, server, "FaceService", legacy), server, t);
        yes(s != null && s.method == UnlockSignals.FACE, "face on Android 10 and 11");

        yes(UnlockSignals.parse(line(t, 999, "FaceService", legacy), server, t) == null, "another process");
        yes(UnlockSignals.parse(line(t, server, "FaceService", legacy), server, t + 1) == null, "older than the lock");
        yes(UnlockSignals.parse(line(t, server, "FaceService", legacy.replace("(true)", "(false)")), server, t) == null,
                "failed match");
        yes(UnlockSignals.parse(line(t, server, "FaceService", legacy.replace("com.android.systemui", "com.bank.app")),
                server, t) == null, "an app's own prompt");
        yes(UnlockSignals.parse(line(t, server, "FaceService", legacy.replace("isBP: false", "isBP: true")),
                server, t) == null, "biometric prompt");
        yes(UnlockSignals.parse(line(t, server, "Biometrics/AuthenticationClient",
                legacy), server, t) == null, "client line that does not name the method");
        yes(UnlockSignals.parse(line(t, server, "Biometrics/AuthenticationClient",
                keyguardFace + " .sensors.fingerprint."), server, t) == null, "line naming both methods");
        yes(UnlockSignals.parse(line(t, server, "KeyguardUpdateMonitor", legacy), server, t) == null, "other tag");
        yes(UnlockSignals.parse("garbage", server, 0) == null, "garbage");
        yes(UnlockSignals.parse(null, server, 0) == null, "null");
        yes(UnlockSignals.parse(line(t, server, "FaceService", legacy), 0, 0) == null, "unknown server");
        yes(UnlockSignals.parse(line(t, server, "FaceService", legacy + "x".repeat(3000)), server, 0) == null, "long");
        yes(UnlockSignals.parse(line(t, server, "FaceService", "onAuthenticated(true), Owner: com.android.systemuix, isBP: false"),
                server, 0) == null, "owner prefix");

        String[] command = UnlockSignals.command(1_766_000_000_007L);
        yes(command[0].equals("/system/bin/logcat"), "fixed binary");
        yes(java.util.Arrays.asList(command).contains("1766000000.007"), "since with padded milliseconds");
        yes(command[command.length - 1].equals("*:S"), "every other tag is silenced");
        for (String part : command) yes(!part.contains(" ") && !part.contains(";") && !part.contains("|"), "no shell syntax");

        // Random lines never produce a signal unless they carry every required part.
        java.util.Random random = new java.util.Random(7);
        String[] tags = {"FaceService", "FingerprintService", "Biometrics/AuthenticationClient", "ActivityManager", "Keystore"};
        String[] parts = {"onAuthenticated(true)", "onAuthenticated(false)", "Owner: com.android.systemui,", "isBP: true",
                ".sensors.face.", ".sensors.fingerprint.", "Owner: com.example,", "hello"};
        for (int i = 0; i < 20000; i++) {
            StringBuilder message = new StringBuilder();
            int n = 1 + random.nextInt(4);
            for (int k = 0; k < n; k++) message.append(parts[random.nextInt(parts.length)]).append(' ');
            String tag = tags[random.nextInt(tags.length)];
            int pid = random.nextBoolean() ? server : 4321;
            UnlockSignals.Signal r = UnlockSignals.parse(line(t, pid, tag, message.toString().trim()), server, t);
            if (r != null) {
                String text = message.toString();
                yes(pid == server && text.startsWith("onAuthenticated(true)") && text.contains("Owner: com.android.systemui,")
                        && !text.contains("isBP: true") && !tag.equals("ActivityManager") && !tag.equals("Keystore"),
                        "signal only with every part: " + tag + " " + text);
            }
        }
        System.out.println(checks + " unlock signal checks passed");
    }
}
