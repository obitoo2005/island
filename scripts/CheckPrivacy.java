import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Privacy regression check that runs without the Android SDK. It reads the sources, the manifest
 * and the accessibility configuration, and fails when any privacy promise in the README could be
 * broken by a change: new permissions, window content access, network or capture code, exported
 * components, backups, external dependencies or notification text in logs.
 */
final class CheckPrivacy {
    /** Every permission the app may request. Adding one is a deliberate review decision. */
    private static final Set<String> ALLOWED = Set.of(
            "android.permission.VIBRATE",
            "android.permission.POST_NOTIFICATIONS");

    private static final Pattern PERMISSION = Pattern.compile("<uses-permission(?:-sdk-23)?\\s+android:name=\"([^\"]+)\"");
    private static final Pattern COMPONENT = Pattern.compile("<(activity|service|receiver|provider)\\b([^>]*)>", Pattern.DOTALL);
    private static final Pattern LOG = Pattern.compile("Log\\.[vdiwe]\\s*\\(([^;]*)\\);", Pattern.DOTALL);

    /** Code that could read the screen, capture media, reach the network or escalate. */
    private static final String[] FORBIDDEN_CODE = {
            "java.net.", "javax.net.", "HttpURLConnection", "new Socket", "WebView", "okhttp",
            "new MediaRecorder", "new AudioRecord", "AudioRecord.Builder", "MediaProjection",
            "takeScreenshot", "getRootInActiveWindow", "getWindows()", "getSource()",
            "findAccessibilityNodeInfosByText", "findAccessibilityNodeInfosByViewId", "event.getText()",
            "Runtime.getRuntime", "ProcessBuilder", "rikka.shizuku", "\"su\"",
            "openCamera", "CameraDevice", "SpeechRecognizer", "LocationManager",
    };

    private static final List<String> failures = new ArrayList<>();

    public static void main(String[] args) throws IOException {
        Path root = Path.of(args.length > 0 ? args[0] : ".");
        Path main = root.resolve("app/src/main");
        String manifest = read(main.resolve("AndroidManifest.xml"));

        Set<String> requested = new TreeSet<>();
        Matcher m = PERMISSION.matcher(manifest);
        while (m.find()) requested.add(m.group(1));
        for (String permission : requested) {
            check(ALLOWED.contains(permission), "Unreviewed permission " + permission);
        }
        check(manifest.contains("android:allowBackup=\"false\""), "Backups must stay off");
        check(!manifest.contains("android:usesCleartextTraffic"), "No network configuration expected");
        check(!manifest.contains("SYSTEM_ALERT_WINDOW"), "Overlay permission must not be requested");

        m = COMPONENT.matcher(manifest);
        while (m.find()) {
            String attributes = m.group(2);
            String name = attribute(attributes, "name");
            if (!"true".equals(attribute(attributes, "exported"))) continue;
            boolean launcher = "dev.island.MainActivity".equals(name);
            check(launcher || attribute(attributes, "permission") != null,
                    "Exported component without a system permission: " + name);
        }

        String service = read(main.resolve("res/xml/island_service.xml"));
        check(service.contains("android:canRetrieveWindowContent=\"false\""), "canRetrieveWindowContent must be false");
        for (String flag : new String[] {"canTakeScreenshot", "canRequestFilterKeyEvents",
                "canRequestTouchExplorationMode", "canPerformGestures", "flagRetrieveInteractiveWindows",
                "flagRequestFilterKeyEvents", "flagReportViewIds", "canRequestFingerprintGestures",
                "isAccessibilityTool=\"true\""}) {
            check(!service.contains(flag), "Accessibility service must not request " + flag);
        }

        String listener = read(main.resolve("java/dev/island/IslandService.java"));
        Matcher events = Pattern.compile("onAccessibilityEvent\\(AccessibilityEvent \\w+\\)\\s*\\{([^}]*)\\}").matcher(listener);
        check(events.find() && events.group(1).replaceAll("//[^\\n]*", "").isBlank(),
                "The accessibility service must ignore every accessibility event");
        check(!service.contains("accessibilityEventTypes"), "No accessibility event types may be requested");

        String build = read(root.resolve("app/build.gradle"));
        check(!Pattern.compile("^\\s*(implementation|api|runtimeOnly)\\b", Pattern.MULTILINE).matcher(build).find(),
                "The app must keep zero runtime dependencies");
        check(build.contains("minSdk 29"), "Android 10 support (minSdk 29) must be kept");

        try (Stream<Path> files = Files.walk(main.resolve("java"))) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                String code = read(file);
                String name = root.relativize(file).toString();
                for (String bad : FORBIDDEN_CODE) {
                    check(!code.contains(bad), name + " uses " + bad);
                }
                Matcher log = LOG.matcher(code);
                while (log.find()) {
                    String call = log.group(1).toLowerCase(java.util.Locale.ROOT);
                    check(!call.matches("(?s).*\\b(title|text|subtitle|body|extras|message|sender|reply)\\b.*"),
                            name + " may log notification content: Log(" + log.group(1).trim() + ")");
                }
            }
        }

        if (!failures.isEmpty()) {
            failures.forEach(failure -> System.err.println("PRIVACY: " + failure));
            System.exit(1);
        }
        System.out.println("Privacy checks passed: " + requested.size()
                + " reviewed permissions, no window content access, network, capture or content logging.");
    }

    private static String attribute(String attributes, String name) {
        Matcher m = Pattern.compile("android:" + name + "=\"([^\"]*)\"").matcher(attributes);
        return m.find() ? m.group(1) : null;
    }

    private static void check(boolean ok, String failure) {
        if (!ok) failures.add(failure);
    }

    private static String read(Path path) throws IOException {
        return Files.readString(path, StandardCharsets.UTF_8);
    }
}
