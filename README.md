# Island for Android

Island puts a Dynamic Island at the top of an Android 12 or later phone (`minSdk = 31` through `targetSdk = 36`). The island shows music (with interactive scrubbing and output route switching), `CallStyle` phone/VoIP calls, timers with rolling numeric digits, navigation, Android 16+ `ProgressStyle` & Android 12–15 `RemoteViews` live updates, charging, low battery warnings, Bluetooth earbuds battery, ringer changes, and camera/mic privacy indicator dots.

## Set up

1. Install `app-phoneTest.apk` and open **Island**.
2. Turn on **Enable Island**.
3. Tap **Turn on Island in Accessibility** and turn Island on. On Android 13 and later, if the switch is greyed out, open App info for Island, tap ⋮ and choose **Allow restricted settings**.
4. Tap **Allow notification access** and allow Island.
5. Optionally grant Bluetooth accessory permission (for earbuds battery), battery optimization exemption, enable **Notification Drop cards**, or fine-tune **Cutout calibration** sliders.

**Try sample activities** puts a seekable music player, a countdown timer, and a segmented live delivery on the island for two minutes. **Show the island when nothing is playing** keeps the idle pill on screen.

## Use it

| Gesture | Result |
| --- | --- |
| Tap | Opens the app behind the activity, growing out of the island |
| Touch and hold (350 ms), or pull down | Expands the island with details, progress, scrubber, and controls |
| Swipe up, or tap outside | Collapses the expanded island |
| Swipe sideways | Cycles between 2+ stacked activities, or hides a single activity until updated |

## What appears on the island

| Source | Shown as | Expanded view |
| --- | --- | --- |
| Media session | Artwork and tinted live waveform | Artwork, title, interactive scrubber, output route pill, previous, play/pause, next |
| `CallStyle` / ongoing call | Incoming call auto-expands; active call shows green glyph and rolling chronometer | Caller avatar, title, Answer / Decline or End call buttons |
| Timer, stopwatch or alarm | Amber glyph and rolling numeric clock | Pause/resume and cancel controls with large rolling clock |
| Live updates (`ProgressStyle` / `RemoteViews` / `EXTRA_PROGRESS`) | App icon or navigation arrow with progress ring / ETA badge | Multi-segment or determinate progress bar, details, and actions |
| System & privacy monitors | Charging, low battery (<20%), ringer bell, Bluetooth earbuds + battery, 6 dp camera (green) / mic (orange) dots | Transient wide alert (`2.4 s`) |
| Notification Drop (optional) | Off by default | Transient card with sender avatar, app badge, and swipe-up dismiss |

## How it works

- **Window & Cutout Geometry.** An accessibility overlay draws above the status bar with a `#000000` OLED surface and `1 dp` `#1F1F24` (40% alpha) hairline border. A separate touch window runs on its own thread and dynamically toggles `FLAG_WATCH_OUTSIDE_TOUCH`. Window bounds only (never app text) are checked to hide cleanly under the Notification Shade or during fullscreen video.
- **Motion.** Closed-form damped springs evaluated on `Choreographer` vsync (`stiffness 380 / damping 0.72` expand, `480 / 0.85` collapse), `RenderEffect` metaball liquid split/merge, vertical rolling digit transitions, and blur crossfades.
- **Haptics.** Uses Android 12+ `VibratorManager` primitives (`PRIMITIVE_CLICK`, `TICK`, `THUD`, `LOW_TICK`) with independent capability caching and predefined/one-shot fallbacks.
- **Lifecycle.** Arbitrates activities by relevance tier (`1000` incoming call → `200` transient alerts), evicts stale non-media Live Activities after 8 hours, shifts the idle pill to prevent OLED burn-in, and never leaves the phone (`no network permission`).

## Measured on a Nubia phone at 165 Hz

| Measure | Result |
| --- | --- |
| Draw time per frame | Under 6.1 ms at the 99th percentile |
| Expand animation | 42 frames, none missed |
| Full press, expand and settle sequence | 4 to 7 frames missed out of about 130 |
| Memory | 24.6 MB total PSS, of which 10.1 MB graphics and 0.9 MB Java heap |
| APK size | 97 KB |

## Known limits

- **Stopped services.** If a task killer or `am force-stop` ends Island's process, Android marks its accessibility service as crashed and doesn't restart it. Island then posts an **Island is paused** notification. Tap it and turn Island off and on again in Accessibility.
- **Haptic strength.** Phones without composition primitives get plain motor pulses. How sharp they feel depends on the vibration motor.
- **Source apps.** The app behind each activity decides what Island can show and which buttons it gets.

## Build

Use JDK 17 or newer and Android SDK Platform 36.

```text
./gradlew :app:assemblePhoneTest
```

The minified APK is written to `app/build/outputs/apk/phoneTest/app-phoneTest.apk` and signed with the local debug key for sideloading.

## Device smoke test

The `smoke` module builds a test APK that instruments itself rather than Island, so running it never restarts Island's process. It posts a real timer notification from its own process, then:

1. touches and holds the island to expand it;
2. swipes up to collapse it;
3. taps it to open the posting app;
4. cancels the notification and waits for the island to clear;
5. switches the ringer between ring and vibrate, waits for each on the island, then restores your mode.

Run it on an unlocked phone with Island set up as described above:

```text
./gradlew :app:assemblePhoneTest :smoke:assembleDebug
adb install -r app/build/outputs/apk/phoneTest/app-phoneTest.apk
adb install -r -g smoke/build/outputs/apk/debug/smoke-debug.apk
adb shell am instrument -w dev.island.fixture/dev.island.fixture.IslandSmoke
```

It prints `PASS` or the step that timed out.
