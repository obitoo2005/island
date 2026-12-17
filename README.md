# Island for Android

Island puts a Dynamic Island at the top of an Android 12 or later phone. The island shows music, calls, timers, navigation, downloads, messages, the flashlight, upcoming alarms, recording, charging, headphones and system notices such as Wi‑Fi and Do Not Disturb. It sits in the status bar, centered on the camera cutout when the phone has one, and can be nudged into place from Settings.

## Set up

1. Install `app-phoneTest.apk` and open **Island**.
2. Turn on **Enable Island**.
3. Tap **Turn on Island in Accessibility** and turn Island on. On Android 13 and later, if the switch is greyed out, open App info for Island, tap ⋮ and choose **Allow restricted settings**.
4. Tap **Allow notification access** and allow Island.

**Try sample activities** puts a music player and a timer on the island for two minutes, and a sample message drops in after a few seconds. **Show the island when nothing is playing** keeps the idle island on screen. It's on by default on phones with a camera cutout.

## Use it

| Gesture | Result |
| --- | --- |
| Tap | Opens the app behind the activity, growing out of the island |
| Touch and hold, or pull down | Expands the island with details and controls |
| Swipe up, or tap outside | Collapses the expanded island |
| Swipe sideways | Swaps the main activity with the one in the small bubble |
| Drag along the music bar | Seeks, when the player allows it |
| Swipe a message banner up | Dismisses it. Pull it down to keep it open |
| Touch the empty island | Opens the clock, date, battery, next alarm and shortcuts |

Tap, double tap, touch and hold and sideways swipes can each be changed under **Gestures**: open the app, show controls, play or pause, change track, or nothing.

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
| New message notification | Sender's picture, dropping down as a banner for 6 seconds | Name, two lines of text, Reply and Mark as read |
| Flashlight on | Torch glyph and brightness | Off button, brightness bar, dimmer and brighter |
| Alarm in the next 12 hours | Moon and alarm time | Twelve-hour sleep dial and time left |
| Alarm set or changed | "Wake up" time and hours of sleep, wide, for 4 seconds | None |
| Screen, voice or camera recording | Breathing red dot and timer | Title, text and the app's actions |
| Wi‑Fi, airplane mode, Do Not Disturb, USB, adaptive brightness, low battery, unlock | Symbol and a word or two, wide, for 3 seconds | None |

Each of these can be turned off under **Live activities** and **Short notices**. Messages respect muted chats, Do Not Disturb and suspended apps. Reply opens a small sheet that hands your text to the messaging app through its own reply button, exactly as the notification shade does. Music players also get their own extra button, such as Like, and a button that picks the speaker or headphones. Timers draw a ring of time left and turn red for their last ten seconds. While a download runs, the island can add the network speed.

Calls take the main island first. Messages, charging, ringer, headphones and other notices come next, then recording, then navigation, timers, media and everything else. Paused media stays for three minutes. Timer clocks come from the notification's chronometer. Island falls back to the post time or to text such as "3 minutes 16 seconds".

## How it works

- **Window.** Android only lets accessibility overlays draw above the status bar, so Island is an accessibility service. It subscribes to no accessibility events. It reads the window under the island and scrolls a list only when you pick the **Scroll to top** gesture. It draws in a full-width window that never takes touches. A second, invisible window the size of the island takes touches on its own thread, so moving it never stalls a frame. Neither window is resized during an animation.
- **Motion.** Every size, position and opacity change is a closed-form spring with SwiftUI's response and damping parameters, stepped on the display's vsync. A gesture that interrupts an animation keeps its velocity. Content fades in through a blur and a slight scale-up. A second activity pinches off into its bubble through a liquid neck.
- **Haptics.** Island uses the vibrator's composition primitives when the phone supports them and predefined effects otherwise. If neither works, it plays short pulses of 7 to 16 ms. It follows the system **Touch feedback** setting and Island's own **Haptic feedback** switch.
- **Data.** A notification listener turns ongoing notifications and media sessions into island items. Artwork is scaled to 160 px once and cached. Since version 0.2.0 Island uses the internet for three things, each with its own switch: synced lyrics from LRCLIB (the song's title, artist, album and length are sent), weather from Open-Meteo (a city you type, or your approximate location), and **Check for updates**, which asks GitHub for the newest release only when you tap it. Location, physical activity, Bluetooth and contacts are asked for only when you turn on weather, steps, headphone battery or contact photos.
- **Idle cost.** Island runs no periodic work. It draws only while something moves, when a clock ticks over, or while music is playing, when the waveform updates at about 30 fps. When the island is hidden, both windows are removed.

## Added in 0.2.0

- **Synced lyrics** under the open music player.
- **Weather** beside the dashboard clock, and **today's steps** beside the date.
- **Pinned apps**: up to four app shortcuts on the dashboard.
- **Hotspot** on and off, and a hotspot activity while it stays on.
- **Payment notices** from Google Wallet, Samsung Pay and PayPal, and from messages that mention an amount paid.
- **Headphone battery level** in the headphones notice.
- **Contact photos** on message banners, apps the island ignores, and **Recent notifications**, the last 50 kept in memory.
- **Scroll to top** as a gesture choice.
- **Island color**, including **Liquid Glass**, a soft shadow and a spinning record style for the player.
- **Face unlock animation**: a face frame that turns into a green check when you unlock.
- **Hindi** translation.
- **Keep Island running**, a quiet notification for phones whose battery saver closes it, and a Quick Settings tile.
- **Check for updates** in Settings.

## Size and position

**Size and position** in Settings moves the island left, right, up or down and changes its width and height, for phones whose camera Android reports imprecisely. The island turns red while you adjust it. **Motion** picks lively springs like an iPhone, smooth ones with less overshoot, or calm ones with no bounce. **Thin outline** adds a faint edge for dark wallpapers.

## Measured on a Nubia phone at 165 Hz

These figures were measured before messages, the dashboard and the other new activities were added.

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
