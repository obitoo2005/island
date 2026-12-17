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

## What was left out, and why

These Kira features would change what Island is, so they were left for a decision:

| Feature | Why it isn't here |
| --- | --- |
| Synced lyrics, weather, in-app updates | Each needs internet access. Island currently sends nothing off the phone |
| Navigation and Clock app screen reading, wallet "Paid" notices, scroll to top | Each needs the accessibility service to read the screen. Island's service is draw-only today |
| Face unlock animation and some toggles | Need Shizuku, an extra app with elevated access |
| Step counter | Needs the physical activity permission |
| Hotspot | Android only exposes it to system apps or through hidden APIs |
| Pinned apps, notification history, per-app rules | Larger features that are worth designing on their own |
| Liquid Glass and colour themes | Island deliberately matches the iPhone's black island |
| Translations | Strings are ready to translate, but no translations were added |
