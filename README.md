# Island Astra 6.3.3

An Android 12+ Dynamic Island based on `island/all-app-support`. This build uses
`dev.island.astra`, so you can keep the original Island installed. Run one overlay at a time.

## Install

1. Open **Actions → Astra APK** on GitHub and select the latest successful run for `astra-6.3`.
2. Download the **Island-Astra-6.3.3** artifact. Extract the ZIP and install **Island-Astra-6.3.3.apk**.
3. Disable the original Island overlay and turn on **Enable Astra**. Follow the highlighted
   **Enable Accessibility** button, select **Island Astra** in Android settings and return.
   Repeat for **Allow notification access**. The guide collapses when complete.
   Astra cannot read window contents. Notification access supplies messages and live activities.
   Recovery alerts are optional under **Manage permissions**.
4. Open **Customize Astra → Adjust Island widths**. Tap **Preview music** for a two-minute
   demo. Drag the first slider for the compact pill. Hold the pill to check the expanded player.
   Each width has its own slider in dp. Tap its value to return to the automatic size.
   **Reset all widths** keeps the height and position. **Reset size and position** resets both.
   **Try sample activities** on the home screen still shows the timer and music together.

The Actions build uses a temporary debug signing key. A later run may require uninstalling only
the previous **Astra** test build, which resets its preferences. No signing key is stored in the repository.

## Controls

- Tap a live activity to open it. Hold or pull down to expand. Swipe up to close.
- Swipe horizontally to switch activities. Drag a supported player's timeline to seek.
- Swipe up on a message card to dismiss it from Astra only. Tap to open the original notification.
- Choose **Off**, **Important**, **Smart** or **All** for message cards. Smart keeps regular alerts
  compact and expands high-importance alerts. All still filters quiet, suspended, secret and
  DND-suppressed alerts. Android can show its own heads-up banner independently.
- One card is shown at a time with up to three waiting. Matching conversation shortcuts or
  notification keys update in place. Repeated content does not extend the timer.
- Exclude individual launcher apps, hide sender and message previews, or turn off individual
  live activities and system events. Alert duration and panel auto-collapse are separate.
- The lock-screen option defaults to off. When enabled it draws only an empty pill with no
  touch target. Live content is cleared while locked. Landscape and screen-off remain hidden.
- Screenshots and screen recordings can include the visible Island. Turn off **Show sender and
  message** under **Customize Astra** to hide chat text and sender details before sharing.

## Indicators and haptics

- Orange indicates a reported microphone recording or an established, unmuted cellular call.
  A busy built-in camera takes priority in green. A green phone icon represents a call.
  Choose a square microphone indicator or disable both indicators under **Customize Astra → Privacy**.
- Astra uses Android audio status and camera availability callbacks while the overlay is enabled,
  unlocked and in portrait. It never opens a microphone or camera. Availability can change for
  other reasons and some phones restrict recording status. Rely on Android’s own privacy indicators.
- Under **Interaction**, test the long-press effect or turn off all Astra feedback. System event
  vibrations have a separate switch and are suppressed in Silent and Do Not Disturb.
  Sensor changes and message arrivals never trigger extra vibration.

## Build and check

GitHub Actions runs Android Lint and JVM regressions on pushes to this branch. It checks the
package and signature before publishing the test APK. Install only the Island-Astra artifact.
The separately signed test fixture is for automation. For local builds use a full JDK 21 and Android SDK Platform 36.

```sh
bash scripts/test-core.sh
bash gradlew :app:lintPhoneTest :app:assemblePhoneTest :smoke:assembleDebug
```

For the device smoke test, use an unlocked phone with both grants, default settings, no demo playing
and Do Not Disturb off. The fixture posts a timer and message, checks swipe, duplicate and tap
behavior, then temporarily changes and restores the ringer. Use a test device.

```sh
adb install -r app/build/outputs/apk/phoneTest/app-phoneTest.apk
adb install -r -g smoke/build/outputs/apk/debug/smoke-debug.apk
adb shell am instrument -w dev.island.fixture/dev.island.fixture.IslandSmoke
```

Manual checks should include locking during an expanded card, unlocking without replaying old
alerts, a music session interrupted by several chats, and a corner cutout with two activities.

Include `[device-test]` in a push commit message to run the smoke test on a fresh Android 14
emulator in Actions after building. The test job also checks that the home and customization
screens open, checks setup progression and saves screenshots separately. Only the test fixture
has capture permissions. In CI it uses virtual devices to check indicator priority and clearing
without reading or saving sensor data. The test also checks an Android media session,
accessibility activation, sleep and wake, width adjustments, screenshots and screen recording.
Add `[full-audit]` alongside `[device-test]` to exercise the same APK on Android 12 and 16 as well.
The guided permission steps and video capture are tested on Android 14. The script is for disposable CI emulators only.
