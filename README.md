# Island for Android

Island puts a Dynamic Island at the top of an Android 12 or later phone. The island shows music, calls, timers, navigation, downloads, charging, headphones and silent mode. It sits in the status bar, centered on the camera cutout when the phone has one.

## Set up

1. Install `app-phoneTest.apk` and open **Island**.
2. Turn on **Enable Island**.
3. Tap **Turn on Island in Accessibility** and turn Island on. On Android 13 and later, if the switch is greyed out, open App info for Island, tap ⋮ and choose **Allow restricted settings**.
4. Tap **Allow notification access** and allow Island.

**Try sample activities** puts a music player and a timer on the island for two minutes. **Show the island when nothing is playing** keeps the idle island on screen. It's on by default on phones with a camera cutout.

## Use it

| Gesture | Result |
| --- | --- |
| Tap | Opens the app behind the activity, growing out of the island |
| Touch and hold, or pull down | Expands the island with details and controls |
| Swipe up, or tap outside | Collapses the expanded island |
| Swipe sideways | Swaps the main activity with the one in the small bubble |

The island appears only while the phone is unlocked and the screen is on.

## What appears on the island

| Source | Shown as | Expanded view |
| --- | --- | --- |
| Media session | Artwork and a waveform in the app's accent color | Artwork, title, scrubber, previous, play/pause, next |
| Ongoing call notification | Call glyph and timer | Answer and end call buttons when the app provides them |
| Timer, stopwatch or alarm notification | Glyph and live clock | Pause or resume and cancel when the app provides them |
| Navigation or progress notification | Arrow or app icon, with a progress ring for downloads | Title, text and the app's actions |
| Charger connected or disconnected | Battery level, wide, for 3 seconds | None |
| Ringer mode change | Bell that shakes, for 3 seconds | None |
| Headphones connected | Headphone glyph, wide, for 3.5 seconds | None |

Calls take the main island first. Charging, ringer and headphones come next, then navigation, timers, media and everything else. Paused media stays for three minutes. Timer clocks come from the notification's chronometer. Island falls back to the post time or to text such as "3 minutes 16 seconds".

## How it works

- **Window.** Android only lets accessibility overlays draw above the status bar, so Island is an accessibility service. It subscribes to no accessibility events, cannot read window content and performs no actions. It draws in a full-width window that never takes touches. A second, invisible window the size of the island takes touches on its own thread, so moving it never stalls a frame. Neither window is resized during an animation.
- **Motion.** Every size, position and opacity change is a closed-form spring with SwiftUI's response and damping parameters, stepped on the display's vsync. A gesture that interrupts an animation keeps its velocity. Content fades in through a blur and a slight scale-up. A second activity pinches off into its bubble through a liquid neck.
- **Haptics.** Island uses the vibrator's composition primitives when the phone supports them and predefined effects otherwise. If neither works, it plays short pulses of 7 to 16 ms. It follows the system **Touch feedback** setting.
- **Data.** A notification listener turns ongoing notifications and media sessions into island items. Artwork is scaled to 160 px once and cached. Nothing leaves the phone, and the app requests no network permission.
- **Idle cost.** Island runs no periodic work. It draws only while something moves, when a clock ticks over, or while music is playing, when the waveform updates at about 30 fps. When the island is hidden, both windows are removed.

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
5. swipes away a message card while keeping its notification in the shade, then posts it again and taps to open it;
6. switches the ringer between ring and vibrate, waits for each on the island, then restores your mode.

Run it on an unlocked phone with Island set up as described above:

```text
./gradlew :app:assemblePhoneTest :smoke:assembleDebug
adb install -r app/build/outputs/apk/phoneTest/app-phoneTest.apk
adb install -r -g smoke/build/outputs/apk/debug/smoke-debug.apk
adb shell am instrument -w dev.island.fixture/dev.island.fixture.IslandSmoke
```

It prints `PASS` or the step that timed out.
