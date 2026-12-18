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
 *
 * <p>The Standard build is held to the original promise: two reviewed permissions, no
 * dependency and no process or Shizuku code. The Advanced build may add only the optional
 * permissions listed below, Shizuku's client library and one reader that runs two fixed
 * commands; anything else fails the check.
 */
final class CheckPrivacy {
    /** Every permission the app may request. Adding one is a deliberate review decision. */
    private static final Set<String> ALLOWED = Set.of(
            "android.permission.VIBRATE",
            "android.permission.POST_NOTIFICATIONS");

    /** The Advanced build's optional permissions. Each is used only after its feature is turned on. */
    private static final Set<String> ADVANCED_ALLOWED = Set.of(
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.BLUETOOTH",
            "android.permission.BLUETOOTH_CONNECT",
            "android.permission.READ_PHONE_STATE",
            "android.permission.READ_CONTACTS",
            "android.permission.READ_CALL_LOG",
            "android.permission.SCHEDULE_EXACT_ALARM",
            "android.permission.INTERNET",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.DETECT_SCREEN_RECORDING");
    /** The Advanced build's one network class, the hosts it may reach and the classes that may call it. */
    private static final String HTTPS_FILE = "app/src/advanced/java/dev/island/advanced/Https.java";
    private static final String HOSTS = "Set.of(\"lrclib.net\", \"api.open-meteo.com\", \"geocoding-api.open-meteo.com\")";
    private static final String WEATHER_FILE = "app/src/advanced/java/dev/island/advanced/Weather.java";
    private static final Set<String> NETWORK_CALLERS = Set.of(
            "app/src/advanced/java/dev/island/advanced/OnlineLyrics.java", WEATHER_FILE);
    /** Weather sends rounded coordinates, the unit and fixed field names, or a typed place name. */
    private static final Set<String> WEATHER_PARAMS = Set.of("latitude", "longitude", "current", "daily",
            "forecast_days", "timezone", "temperature_unit", "name", "count", "language", "format");
    /** The only query parameters online lyrics may send: the song's title and artist, or the person's own search. */
    private static final Set<String> LYRICS_PARAMS = Set.of("q", "track_name", "artist_name");
    /** Where Shizuku and the process API may appear in the Advanced build, and nowhere else. */
    private static final String SHIZUKU_FILE = "app/src/advanced/java/dev/island/advanced/ShizukuLink.java";
    private static final String CALLER_FILE = "app/src/advanced/java/dev/island/advanced/CallerDetails.java";
    private static final String READER_FILE = "app/src/advanced/java/dev/island/advanced/UnlockReader.java";
    private static final Set<String> COMMANDS = Set.of(
            "new ProcessBuilder(UnlockSignals.command(since))",
            "new ProcessBuilder(\"/system/bin/pidof\", \"system_server\")");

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
            "ContactsContract", "CallLog.Calls",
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

        String walletListener = read(main.resolve("java/dev/island/events/IslandListener.java"));
        check(walletListener.contains("!Redaction.paymentApp(pkg) && n.actions != null")
                        && walletListener.contains("!pkg.equals(action.actionIntent.getCreatorPackage())")
                        && walletListener.contains("preview && !payment &&")
                        && walletListener.contains("Redaction.protectedMessage(words[0], words[1])"),
                "Wallet notifications must not offer transaction actions or inline replies");
        check(walletListener.contains("preview && !payment && message(n,")
                        && walletListener.contains("target.isBroadcast()")
                        && walletListener.contains("target.equals(readTarget(current))")
                        && walletListener.contains("hideSensitive(pkg, text(n.getShortCriticalText()"),
                "Read actions need a fresh source and short previews need filtering");
        String view = read(main.resolve("java/dev/island/ui/IslandView.java"));
        String lyric = view.substring(view.indexOf("private String lyric("), view.indexOf("private void drawExpandedTimer"));
        check(lyric.contains("item.id.startsWith(\"sample:\")")
                        && lyric.indexOf("sample:") < lyric.indexOf("LyricsStore.find("),
                "Demo titles must stay out of lyric lookups");
        check(view.contains("m.networkRate && state == EXPANDED")
                        && !view.contains("getUidRxBytes") && !view.contains("getUidTxBytes"),
                "Traffic measurements must be aggregate and visible only on expanded cards");
        int optional = advanced(root);

        if (!failures.isEmpty()) {
            failures.forEach(failure -> System.err.println("PRIVACY: " + failure));
            System.exit(1);
        }
        System.out.println("Privacy checks passed: " + requested.size()
                + " reviewed permissions, no window content access, network, capture or content logging.");
        System.out.println("Advanced build checks passed: " + optional
                + " optional permissions, Shizuku confined to one class, two fixed reader commands, HTTPS to reviewed hosts through one class.");
    }

    /** Checks the Advanced build's own manifest and sources. Returns its optional permission count. */
    private static int advanced(Path root) throws IOException {
        Path flavor = root.resolve("app/src/advanced");
        check(!Files.exists(root.resolve("app/src/standard/AndroidManifest.xml")),
                "The Standard build must not add a manifest of its own");
        String manifest = read(flavor.resolve("AndroidManifest.xml"));
        Set<String> requested = new TreeSet<>();
        Matcher m = PERMISSION.matcher(manifest);
        while (m.find()) requested.add(m.group(1));
        for (String permission : requested) {
            check(ADVANCED_ALLOWED.contains(permission), "Unreviewed Advanced permission " + permission);
        }
        for (String forbidden : new String[] {"USE_EXACT_ALARM", "WRITE_CALL_LOG", "WRITE_CONTACTS", "ACCESS_FINE_LOCATION",
                "READ_LOGS", "RECORD_AUDIO", "CAMERA", "SYSTEM_ALERT_WINDOW", "QUERY_ALL_PACKAGES",
                "ACCESS_BACKGROUND_LOCATION"}) {
            check(!manifest.contains("android.permission." + forbidden), "Advanced build must not request " + forbidden);
        }
        m = COMPONENT.matcher(manifest);
        while (m.find()) {
            String attributes = m.group(2);
            if (!"true".equals(attribute(attributes, "exported"))) continue;
            check("rikka.shizuku.ShizukuProvider".equals(attribute(attributes, "name"))
                            && "android.permission.INTERACT_ACROSS_USERS_FULL".equals(attribute(attributes, "permission")),
                    "Advanced exported component must be Shizuku's provider behind its system permission");
        }
        String build = read(root.resolve("app/build.gradle"));
        Matcher dependency = Pattern.compile("^\\s*(\\w+)\\s+'([^']+)'", Pattern.MULTILINE).matcher(
                build.substring(Math.max(0, build.indexOf("dependencies {"))));
        while (dependency.find()) {
            check(dependency.group(1).equals("advancedImplementation")
                            && dependency.group(2).startsWith("dev.rikka.shizuku:"),
                    "Only the Advanced build may depend on Shizuku's client: " + dependency.group(0).trim());
        }
        try (Stream<Path> files = Files.walk(flavor.resolve("java"))) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                String code = read(file);
                String name = root.relativize(file).toString().replace('\\', '/');
                for (String bad : FORBIDDEN_CODE) {
                    boolean shizuku = bad.equals("rikka.shizuku") && name.equals(SHIZUKU_FILE);
                    boolean process = bad.equals("ProcessBuilder") && name.equals(READER_FILE);
                    boolean caller = (bad.equals("ContactsContract") || bad.equals("CallLog.Calls"))
                            && name.equals(CALLER_FILE);
                    boolean network = (bad.equals("java.net.") || bad.equals("javax.net.")) && name.equals(HTTPS_FILE);
                    boolean location = bad.equals("LocationManager") && name.equals(WEATHER_FILE);
                    if (!shizuku && !process && !caller && !network && !location) {
                        check(!code.contains(bad), name + " uses " + bad);
                    }
                }
                // The network is reached through one reviewed class, over HTTPS, to reviewed hosts.
                check(!code.contains("http://"), name + " names a plain http address");
                if (name.equals(HTTPS_FILE)) {
                    check(code.contains("static final Set<String> HOSTS = " + HOSTS + ";"),
                            "The network class must list exactly its reviewed hosts");
                    check(code.contains(".scheme(\"https\")") && !code.contains("HttpURLConnection")
                                    && code.contains("setInstanceFollowRedirects(false)")
                                    && code.contains("if (!HOSTS.contains(host)) throw"),
                            "The network class must use HTTPS, refuse other hosts and not follow redirects");
                    check(!code.contains("Cookie") && !code.contains("ANDROID_ID") && !code.contains("Settings.Secure"),
                            "The network class must send no cookies or device identifiers");
                } else if (code.contains("Https.")) {
                    check(NETWORK_CALLERS.contains(name), name + " reaches the network outside the reviewed features");
                }
                if (name.equals(WEATHER_FILE)) {
                    // Approximate location, read once on request, rounded before it is kept or sent.
                    check(!code.contains("requestLocationUpdates") && !code.contains("requestSingleUpdate")
                                    && !code.contains("ACCESS_FINE_LOCATION") && !code.contains("GPS_PROVIDER")
                                    && !code.contains("addProximityAlert") && !code.contains("FusedLocation"),
                            "Weather must read approximate location once and never follow it");
                    check(code.contains("putString(LAT, rounded(latitude))") && code.contains("putString(LON, rounded(longitude))")
                                    && code.contains("String.format(Locale.ROOT, \"%.2f\", degrees)"),
                            "Weather must round coordinates before keeping them");
                    Matcher param = Pattern.compile("params\\.put\\(\"([^\"]+)\"").matcher(code);
                    while (param.find()) {
                        check(WEATHER_PARAMS.contains(param.group(1)), "Weather must not send " + param.group(1));
                    }
                    check(code.contains("if (!on(prefs) || prefs.getString(LAT, null) == null) return null;"),
                            "Weather must stay off until turned on");
                }
                if (name.endsWith("/OnlineLyrics.java")) {
                    Matcher param = Pattern.compile("params\\.put\\(\"([^\"]+)\"").matcher(code);
                    int params = 0;
                    while (param.find()) {
                        params++;
                        check(LYRICS_PARAMS.contains(param.group(1)), "Online lyrics must not send " + param.group(1));
                    }
                    check(params > 0 && code.contains("if (!on(prefs)"), "Online lyrics must stay off until turned on");
                }
                if (name.equals(READER_FILE)) {
                    Matcher call = Pattern.compile("new ProcessBuilder\\([^;]*?\\)(?=\\s*\\.)").matcher(code);
                    int count = 0;
                    while (call.find()) {
                        count++;
                        check(COMMANDS.contains(call.group()), "Unreviewed command in the unlock reader: " + call.group());
                    }
                    check(count == COMMANDS.size(), "The unlock reader must run exactly its two reviewed commands");
                    check(!code.contains("FileOutputStream") && !code.contains("FileWriter"),
                            "The unlock reader must not write files");
                }
                // Contacts and the call log are read in one reviewed class, by single lookups only.
                boolean callerFile = name.equals(CALLER_FILE);
                for (String api : new String[] {"ContactsContract", "CallLog"}) {
                    if (!callerFile) check(!code.contains(api), name + " uses " + api + " outside the caller lookup");
                }
                if (callerFile) {
                    check(!code.contains("Contacts.CONTENT_URI") && !code.contains("Phone.CONTENT_URI")
                                    && !code.contains("Data.CONTENT_URI"),
                            "The caller lookup must not query the whole address book");
                    check(!code.contains(".insert(") && !code.contains(".update(") && !code.contains(".delete("),
                            "The caller lookup must not change contacts or the call log");
                    Matcher query = Pattern.compile("CallLog\\.Calls\\.CONTENT_URI\\.buildUpon\\(\\)\\s*"
                            + "\\.appendQueryParameter\\(CallLog\\.Calls\\.LIMIT_PARAM_KEY").matcher(code);
                    int limited = 0;
                    while (query.find()) limited++;
                    int all = code.split("CallLog\\.Calls\\.CONTENT_URI", -1).length - 1;
                    check(all > 0 && limited == all, "Every call log query must carry a row limit");
                }
                Matcher log = LOG.matcher(code);
                while (log.find()) check(false, name + " must not write to the log");
            }
        }
        check(manifest.contains("android:networkSecurityConfig=\"@xml/network_security_config\""),
                "The Advanced build must name its network security config");
        String network = read(flavor.resolve("res/xml/network_security_config.xml"));
        check(network.contains("cleartextTrafficPermitted=\"false\"") && !network.contains("src=\"user\"")
                        && !network.contains("<domain-config"),
                "The Advanced build must refuse plain http and trust only system certificates");
        String signals = read(flavor.resolve("java/dev/island/advanced/UnlockSignals.java"));
        check(signals.contains("{\"/system/bin/logcat\", \"-v\", \"epoch\"") && !signals.contains("\"sh\"")
                && !signals.contains("\"-c\""), "The log reader command must stay fixed and run no shell");
        return requested.size();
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
