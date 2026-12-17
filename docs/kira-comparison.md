# Island compared with Kira's Dynamic Island

This compares Island with [Akira9021/Dynamic-island-](https://github.com/Akira9021/Dynamic-island-) ("Kira") as of its newest tag, **v1.7.4** (version code 53). Kira has no 7.0.x release: its tags run from the 1.x series up to 1.7.4.

## Licence

Kira's repository has no licence file, so all rights stay with its author. Nothing from Kira was copied into Island. This branch adds the same kinds of features, written from scratch in Island's own style.

## Side by side

| | Island (before this branch) | Kira 1.7.4 |
| --- | --- | --- |
| Language and UI | Java, hand-drawn canvas, no libraries | Kotlin 2.1, Jetpack Compose, Material 3 |
| Code size | About 4,300 lines of Java | About 27,400 lines in 166 Kotlin files |
| Android versions | 12 and later (minSdk 31), targets 36 | 8 and later (minSdk 26), targets 35 |
| APK size | 97 KB | Not measured here |
| Permissions | Vibrate, post notifications | Internet, contacts, call log, phone state, answer calls, activity recognition, write settings, install packages, exact alarms, Bluetooth, special foreground service and more |
| Accessibility service | Draws only. Requests no events and can't read the screen | Reads window content and can take screenshots, used for navigation apps, the Clock app and wallet payments |
| Network | None | Lyrics, weather and in-app updates |
| Extra system access | None | Shizuku for face unlock and some settings |
| Motion | Closed-form springs on vsync, one window that never resizes while animating, blur cross-fades, liquid bubble split | Compose animations, several expansion styles, Liquid Glass |
| Activities | Music, calls, timers, navigation, downloads, charging, ringer, headphones | All of those, plus messages with reply, flashlight, alarms and sleep dial, stopwatch, recording, network speed, hotspot, many system notices, steps, weather, pinned apps, notification history |
| Customisation | Two switches | Gestures, position and size calibration, colours, outline, shadow, styles, per-app rules |
| Languages | English | 9 languages |
| Tests and CI | One on-device smoke test | About 60 unit test files and GitHub Actions with signed releases |

## Which is better

Neither wins outright.

- **Kira is better for breadth.** It does far more, in more languages, with more settings, and it has real unit tests and a release pipeline.
- **Island is better for privacy, weight and motion.** It has no internet access, cannot read the screen, asks for almost no permissions, fits in under 100 KB and does no work while nothing moves. Its animation engine is built so the window never resizes mid-animation, which is why it stays smooth at 165 Hz.

This branch closes most of the feature gap while keeping Island's privacy and performance.

## What this branch adds

- **Message banners.** New messages drop down with the sender's picture, two lines of text, **Reply** and **Mark as read**. Reply sends through the app's own notification reply, as the shade does. Muted chats, Do Not Disturb and suspended apps are respected.
- **Flashlight.** Shows while the torch is on, with an off button and brightness steps on phones that support them.
- **Alarms.** A moon in the 12 hours before the next alarm, a sleep dial when expanded, and a "Wake up" banner when an alarm is set.
- **Recording.** A breathing red dot while the screen, voice or camera is recorded.
- **System notices.** Wi‑Fi, airplane mode, Do Not Disturb, USB, adaptive brightness, low battery at 20, 10 and 5 percent, unplugging, unlocking, and headphones disconnecting as well as connecting.
- **Calls.** The caller's picture, and incoming calls open as a banner with the calling app's own answer and decline buttons.
- **Music.** Drag along the bar to seek, the player's own extra button (such as Like) and a speaker picker.
- **Timers.** A ring of time left and a red clock in the last ten seconds.
- **Charging.** Time until full.
- **Network speed** while a download runs.
- **Idle dashboard.** Touch the empty island for the time, date, battery, next alarm, flashlight and 5 and 15 minute timers.
- **Settings.** Every activity and notice can be turned off. Tap, double tap, touch and hold and sideways swipes are configurable. Position and size calibration with a red island while adjusting, a thin outline, three motion styles and a haptics switch.
- **Build check.** A GitHub Actions workflow builds the APK on every push.

Two new permissions were needed: seeing whether Wi‑Fi is connected (`ACCESS_NETWORK_STATE`) and asking the clock app to start a timer (`SET_ALARM`). Neither gives internet access.

## Second round: the rest of Kira's features

At the owner's request, this branch now also adds the features that need internet, screen reading or extra permissions. They were written from scratch, not copied.

| Feature | How Island does it |
| --- | --- |
| Synced lyrics | LRCLIB, matched by title, artist, album and length |
| Weather | Open-Meteo, from a typed city or approximate location |
| In-app updates | Asks GitHub for the newest release when you tap **Check for updates** |
| Scroll to top | A gesture choice that finds the biggest list on screen and scrolls it back |
| Wallet "Paid" notices | From Google Wallet, Samsung Pay and PayPal notifications, and messages that mention an amount |
| Step counter | The phone's step sensor, counted from midnight |
| Hotspot | Android's hotspot broadcast |
| Pinned apps, hidden apps, notification history | Dashboard shortcuts, an ignore list and the last 50 notifications in memory |
| Colours, shadow, player style | Five island colours, a soft shadow and a spinning record |
| Keep alive and Quick Settings tile | A quiet foreground notification and a tile that turns Island on and off |
| Headphone battery and contact photos | Bluetooth battery broadcast and the contacts provider |
| Liquid Glass | An island colour that is see-through, with a sheen from the top and a light rim |
| Face unlock animation | A face frame that turns into a green check when you unlock |
| Hindi | Every string translated |

## Still not here

| Feature | Why |
| --- | --- |
| Detecting face unlock itself, and Shizuku toggles | Need Shizuku, an extra app with elevated access, and hidden system calls. The face animation plays after any unlock instead |
| Reading navigation and Clock app screens | Navigation and timers already come from their notifications |
| Blur behind Liquid Glass | Android can't blur only the area behind an overlay this shape |
| Other languages | Only Hindi so far |
| Tests on a phone | Nothing in this round has been run on a device yet |
