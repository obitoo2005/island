# Andronymic 6.5.2

An Android 12+ Dynamic Island based on `island/all-app-support`. This build uses
`dev.island.astra`, so you can keep the original Island installed. Run one overlay at a time.

## Install

1. **Andronymic-Preview-6.5.2.apk** installs alongside the original app. Turn off the original
   overlay before enabling Preview. Select **Andronymic Preview** for both Android permissions.
   The two installations have independent settings. Keep the old installation to retain its data.
   A standard build can update an existing installation only when their signing keys match.
2. Enable the app. Follow the highlighted **Enable Accessibility** button, select the
   matching installation in Android settings and return.
   Repeat for **Allow notification access**. The guide collapses when complete.
   Andronymic cannot read window contents. Notification access supplies messages and live activities.
   Recovery alerts are optional under **Manage permissions**.
3. Auto-fit uses Android's screen dimensions and camera outline. It falls back to reported bounds
   when no outline is available and moves below broad notches. It needs no camera permission.
4. Open **Customize**. Select **Notifications**, **Size and position**, **Live activities**,
   **Privacy** or **Controls and haptics**. Each button opens its own page. Changes save immediately.

## Andronymic 6.5.2

Expanded notifications and activities use about 84% of the phone width by default, up to
352 dp. The contents are 8% smaller and controls keep their tap areas. Compact alerts and
the music player retain their previous sizes. Long messages can still wrap to two lines.

Tap **About** for the installed version, build number, Android version and a summary of
how Andronymic uses permissions.

## Island controls

- **Size and position** groups controls under **Pill and position**, **Music player**
  and **Activity cards**. Under **Activity cards**, turn on **Custom card sizes** to
  use manual widths and apply the pill height and corner settings to cards. The default
  works without adjustment. Position controls still move the entire island.
- **Notification styles by app** is in **Customize Andronymic → Notifications**. Search by app or package,
  then choose the global style, compact, expanded, app name only, or mute. Muting a card keeps
  that app's live activities. Excluding the app hides both. Global filters and hidden previews
  take priority over overrides.
- **Privacy mode** hides the entire Island, dismisses replies and clears queued messages.
  Add **Andronymic privacy** from the Android Quick Settings tile editor for one-tap access.
  Turn it on before sharing your screen and off when finished. It only affects Andronymic.
  Android's own banners and other apps stay visible.
- **Quick replies** appear on expanded cards when the originating app supplies a compatible
  free-text reply action. Hold a compact message, tap the **reply arrow** on the right, check the recipient and app,
  then tap **Send**. The app receives the response through Android RemoteInput. Andronymic does
  not store drafts. Cancel, screen lock, privacy mode or a two-minute timeout closes the editor.
  A changed or missing message requires reopening the conversation. Turn off **Quick replies**
  to hide the button.
- **Deliveries and rides** use status updates in notifications. The English fallback recognizes
  common delivery and ride phrases. Numeric progress and milestones come from the source app.
  No GPS or network connection is used. Ordinary status posts expire after two hours at most.
  Ongoing items follow the source notification. Availability depends on the source app.
- **Player content size** sits below **Expanded player** in **Size and position → Music player**.
  Leave it at **Auto · 50%** for the earlier screen-based proportions. Slide left for a
  smaller player or right for a larger one. This scales the artwork, text, timeline and
  controls together while keeping the chosen width and full button tap areas.

## Controls

- Tap a live activity to open it. Hold or pull down to expand. Swipe up to close.
- Swipe horizontally to switch activities. Drag a supported player's timeline to seek.
- Swipe up on a message card to dismiss it from Andronymic only. Tap to open the original notification.
- Choose **Off**, **Important**, **Smart** or **All** for message cards. Smart is the fresh-install default. It keeps regular alerts
  compact and expands high-importance alerts. All still filters quiet, suspended, secret and
  DND-suppressed alerts. Android can show its own heads-up banner independently.
- One card is shown at a time with up to three waiting. Matching conversation shortcuts or
  notification keys update in place. Repeated content does not extend the timer.
- Exclude individual launcher apps, hide sender and message previews, or turn off individual
  live activities and system events. Alert duration and panel auto-collapse are separate.
- The lock-screen option defaults to off. When enabled it draws only an empty pill with no
  touch target. Live content is cleared while locked. Landscape and screen-off remain hidden.
- Screenshots and screen recordings can include the visible Island. Turn off **Show sender and
  message** under **Customize → Notifications** to hide chat text and sender details before sharing.

## Indicators and haptics

- Orange indicates a reported microphone recording or an established, unmuted cellular call.
  A busy built-in camera takes priority in green. A green phone icon represents a call.
  Choose a square microphone indicator or disable both indicators under **Customize Andronymic → Privacy**.
- Andronymic uses Android audio status and camera availability callbacks while the overlay is enabled,
  unlocked and in portrait. It never opens a microphone or camera. Availability can change for
  other reasons and some phones restrict recording status. Rely on Android’s own privacy indicators.
- Under **Controls and haptics**, test the long-press effect or turn off all Andronymic feedback. System event
  vibrations have a separate switch and are suppressed in Silent and Do Not Disturb.
  Sensor changes and message arrivals never trigger extra vibration.

## Build and check

Use a JDK 21, Android SDK Platform 36, Build Tools 36.0.0 and Linux with Bash and zip.
Set `ANDROID_HOME` to the SDK directory. The local script runs the regression tests, compiles
the app with AAPT2, javac and D8, aligns and signs it, and checks the package and permissions.
It needs no network. The APK and SHA-256 checksum are in `app/build/outputs/local/`.
Keep the generated test keystore outside the checkout. Reuse the same local test key for updates.
This build is for testing only.

```sh
bash scripts/build-local.sh --preview
```

Omit `--preview` to build the standard package with its own local key.

For the Gradle variant, Android Lint and the separate smoke fixture, run the following with
the Gradle dependencies available. The Gradle debug signing key is separate from the local test key.

```sh
bash scripts/test-core.sh
bash gradlew :app:lintPhoneTest :app:assemblePhoneTest :smoke:assembleDebug
```

Ordinary pushes skip hosted jobs. Include `[build-apk]` in the head commit message only
when you want Actions to build and lint. The hosted runner uses a temporary test signing key.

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
