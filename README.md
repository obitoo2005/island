# Andronymic 7.4.0

An Android 10+ notification and live activity overlay. This branch, `android10-support`,
continues 7.0.3 and keeps its sizing exactly. The standard package is `dev.island.astra`
(build 70400). The Advanced build, `dev.island.astra.advanced`, installs beside it.

## Install

1. Install **Andronymic-7.4.0.apk** (Standard) or **Andronymic-Advanced-7.4.0.apk** for testing. An update to an existing installation requires
   the same signing key. Export your profiles before removing a differently signed installation.
   Each installation has its own settings. If Standard and Advanced are both turned on, only Advanced draws.
2. Enable the app. Follow the highlighted **Enable Accessibility** button, select the
   matching installation in Android settings and return.
   Repeat for **Allow notification access**. The guide collapses when complete.
   Andronymic cannot read window contents. Notification access supplies messages and live activities.
   Recovery alerts are optional under **Permissions**.
3. Tap **Try sample activities** to open **Preview studio**. Choose one of 57 examples,
   including a call, player, message or three simultaneous activities. Use the sizing links to
   adjust the fit while the preview runs. Restart or stop it from the studio. A real incoming
   call ends the preview. Samples time out after two minutes.
4. Open **Settings** for notification rules, live activities, privacy,
   controls, appearance, diagnostics and profiles. Changes save immediately.

## Silk

- **Island** shows a local demonstration, even before permissions are granted. Select a music,
  message, call or timer example. Tap the black preview to expand it. Its playback controls
  affect the sample only. Use **Try sample activities** to exercise the actual overlay.
- **Design** stages music width, pill height adjustment, vertical offset and the app ribbon
  material. Select an axis and drag the ruler. Tap the preview for a simulated lock screen.
  **Reset** stages Auto for those axes and restores the Silk ribbon. **Apply design** saves
  the staged changes. Back discards them. **Motion** opens the existing live settings.
- **Settings** includes search and the complete **Design and tools** group below **System**.
  Use **Size and position** for the independent dimensions, exact values and camera controls.
  **Activity panels** opens the private, unlocked pages. In Advanced, the **Advanced** row
  jumps to optional permissions in **Privacy**.
- **Appearance → Reduce motion** and Android's animator setting disable the decorative motion.
  The preview uses bundled artwork, a rendered mesh and simulated audio bars. It needs no
  microphone, network, wallpaper or keyguard access.

## Automatic sizing

Auto uses the shorter screen dimension in dp, the status bar and the camera outline or its
reported bounds. On corner-camera phones and phones with broad or tall notches, the pill
sits below the status bar to leave the clock and system icons clear. A large screen or a
tall status bar won't make it grow indefinitely. **Balanced** is the default.

| Surface | Balanced Auto |
| --- | --- |
| Idle pill | 50–68 dp wide, 24–28 dp tall |
| Compact player | Up to 124 dp wide |
| Compact alerts and activities | Up to 156 dp wide, allowing for camera clearance |
| Charging and headphones | Up to 210 dp wide |
| Expanded cards | About 73% of the short side, up to 288 dp |
| Expanded player | About 76% of the short side, up to 300 dp |

Very narrow screens reserve space for controls and clamp widths to the available space.
For a smaller or larger starting point, open **Appearance → Auto appearance** and choose
**Compact** or **Immersive**. Saved manual widths take priority. Tap a width value to
return it to Auto, or use **Size and position → Reset size and position** to reset all sizing.

Tap **About** for the installed version, build number, Android version and a summary of
how Andronymic uses permissions.

## New in 7.3

- **Android 12 reliability.** Android 12 can deliver the "screen off" broadcast a couple of
  seconds late, after the phone has already woken and been unlocked again. Andronymic used to
  take that late broadcast as a real sleep and pause, so a message that arrived in those
  seconds never showed. It now still clears private content at that moment, but resumes at
  once when the phone is in fact awake and unlocked, and shows what arrived since the unlock.
  If the lock screen still reports itself as locked for a moment after an unlock, the island
  checks again a few times, for about six seconds at most, and then stops. A message that
  reaches Android after the unlock but before Android tells the island about the unlock is
  also shown now: the island remembers which posts arrived while the phone was really locked
  and treats any other post since the lock as new. The overlay and the listener hear that late
  broadcast separately and in either order, so the overlay now asks the listener for its
  current state after it clears, and a late blank can no longer hide a message that just came.
- **Screen recording (Advanced, Android 15 and later).** An optional event shows a red
  recording pill with a running clock while the screen is recorded or shared. Android tells an
  app only whether its own windows are in a recording, so this works while the island's
  window is on screen. It uses Android's normal "detect screen recording" permission, granted
  at install, and reads nothing about the recording itself.
- **Shizuku status and guide (Advanced).** A status page shows whether Shizuku is installed and
  running, how it was started, whether Andronymic is allowed, whether the log is being read
  right now and when the last face or fingerprint signal was seen. A guide explains how to
  start Shizuku with wireless debugging, or with adb on Android 10.
- **Search finds Advanced settings.** The settings search now also finds the Advanced build's
  own settings, such as weather, online lyrics, Shizuku and the optional permissions.
- **Wallet states.** A payment app's notification now shows done, received, refunded, pending,
  failed or needs action with its own colour and badge on the card. The state comes only from
  the app's own words: "paid" or "sent" counts as done only when nothing says pending, failed
  or declined, and an ongoing notification is always pending. Amounts stay hidden by default.
  Andronymic never asks for card details, never starts a payment and never draws anything that
  looks like a bank or system confirmation screen. Preview studio has samples for each state.
- **Both builds installed.** When the Standard and Advanced builds are both turned on, only
  the Advanced island draws and the Standard home screen says so; turning Advanced off brings
  Standard back at once. The two keep their own package names and settings.
- **Timers.** Up to three timers at once, each with pause, resume, restart and cancel. They
  survive the app being closed, a restart of the phone and clock changes, and finish with a
  notification, vibration and an optional sound. In Advanced, exact alarms can be turned on;
  Android 12 and later then ask you to allow "Alarms and reminders" for the app.
- **Charging, installs and displays.** The charging banner says fast, wired, USB, wireless or
  dock where Android reports it. App install progress and external displays each have their
  own switch, off by default.
- **Caller names, photos and call details (Advanced).** Two more optional features:

  | Advanced feature | Permission | Used for, and nothing else |
  | --- | --- | --- |
  | Caller names and photos | Contacts | One lookup of the one number or contact link that a call's own notification names. Returns the name and thumbnail photo only. The address book is never listed or searched |
  | Missed and finished call details | Call log | The newest call log entry, read once a call ends, for who it was, how long it lasted, which SIM, and whether it was missed or declined; plus a count of today's new missed calls among the newest 20 entries |

  Results stay in memory while the app runs and are dropped when either permission changes.
  Android's Telecom API gives held, muted and conference states only to the default phone app,
  so those are shown only when the phone app's own notification says so. Andronymic does not
  ask to become the default phone app. VoIP calls (WhatsApp, Telegram, Meet and others) come
  from their own call notifications, with their own caller photos, and need no permission.
- **Online synced lyrics (Advanced, off by default).** When no file in your lyrics folder
  matches the song, Andronymic can look it up on [LRCLIB](https://lrclib.net), a free
  community lyrics database. Turning it on shows exactly what is sent first.

  | Sent to | When | What is sent | What is not |
  | --- | --- | --- | --- |
  | `https://lrclib.net/api/search` | The player is open, no local file matches, and the song has not been looked up in the last 30 minutes | The song title and artist, and the app name `Andronymic/7.4.0` | No account, location, device ID, contacts or history |

  Timed lyrics are preferred; plain lyrics are spread evenly across the song and marked with
  ≈, and that fallback can be turned off. Instrumental tracks show ♪ Instrumental. You can
  search by hand and pick the right result, use an LRC file for one song, and keep or clear
  the lyrics stored on the phone. The Advanced build reaches the network only through one
  class, over HTTPS, to a fixed list of hosts, with plain http refused by its network security
  config. The Standard build still has no network permission at all.
- **Weather on the at-a-glance card (Advanced, off by default).** Temperature, sky and today's
  high and low from [Open-Meteo](https://open-meteo.com), which needs no account or key.

  | Sent to | When | What is sent |
  | --- | --- | --- |
  | `https://api.open-meteo.com/v1/forecast` | At most every 30 minutes, only while the card is open | The chosen place's coordinates rounded to two decimals (about 1 km), and the unit |
  | `https://geocoding-api.open-meteo.com/v1/search` | When you search for a city | The name you type and the phone's language |

  The place is a city you pick, or this phone's approximate location read once when you tap
  "Use my approximate location once" (approximate location permission, asked for only then).
  The location is never followed or read in the background. Weather older than three hours
  is not shown.

## New in 7.2

- **Two builds.** **Standard** keeps the same two grants as before: accessibility for drawing
  the island and notification access. **Advanced** adds optional features, each off until you
  turn it on, and asks for a permission only at that moment. Every Advanced feature falls back
  to Standard behaviour when its permission is refused or withdrawn.

  | Advanced feature | Permission | Used for, and nothing else |
  | --- | --- | --- |
  | Wi-Fi connected and disconnected | Network state (granted at install, never shown) | Whether Wi-Fi is up. No network name, no traffic |
  | Bluetooth device connected and battery | Nearby devices, on Android 12+ | Name and battery level of audio devices as they connect |
  | Call ended with its length | Phone, on Android 12+ | The call state: ringing, in a call, idle. No numbers, contacts or call log |
  | Face or fingerprint unlock motif | Shizuku, a separate app you install and authorize | Two filtered system log lines that say a lock screen unlock succeeded and by which sensor |

  The unlock reader runs only between the lock screen appearing and a few seconds after
  Android reports the unlock. It reads nothing but those two log tags from the system process,
  keeps no log text, and shows the generic unlock whenever the method is unclear. It never
  shows an unlock before Android confirms one.
- **Lock and unlock.** A closed padlock shows while the phone is locked and private content is
  hidden. On unlock the padlock opens, then the island returns to what it showed before. Earlier
  notifications don't replay, and a call or a new message ends the motif at once. Both have
  their own switches under **Privacy**.
- **System events.** Do Not Disturb, battery low, critical and full, charger unplugged, battery
  saver, flashlight, airplane mode and NFC, each with its own motif and switch.
- **Calls, recording and transfers.** Missed calls, call ended and recording stopped have their
  own motifs. File transfers from Bluetooth, Quick Share and Nearby Share show a transfer motif.
- **Payments and codes.** Wallet and payment app alerts show a card motif with amounts hidden
  until you choose to show them. Card numbers are always masked, and one-time codes are masked
  by default. Andronymic never stores or sends any of this.
- **Countdown timer.** **Live activities → Built-in tools** starts a 1 to 60 minute timer with a
  progress ring in every island size. It is best effort: Android may delay it when the phone
  is deeply asleep, so use the Clock app for anything that must ring on time.
- **Music.** **Vinyl artwork** turns album art into a record that turns with playback. **Lyrics
  from a folder** shows the current line of a synced `.lrc` file in place of the artist. Pick
  the folder with Android's folder picker; Andronymic reads only that folder and downloads
  nothing.
- **Settings search** on the **Settings** page finds any setting and opens its page at it.

## New in 7.1

- **Camera alignment and position.** **Size and position → Pill and position → Position**
  has **Camera alignment**: Auto, Beside the camera or Below the status bar. Auto keeps the
  7.0.3 placement. Some phones, most often on Android 10 and 11, report a camera area that
  covers the whole status bar, so Auto put the island below it. **Beside the camera** keeps
  it on the camera row. The vertical and horizontal offsets now move in 0.1 dp steps, reach
  the top of the screen and go up to 160 dp down. Tap a value to type it, or use the arrows.
  **Reset position** returns only the position to Auto. Sizes are unchanged and saved
  positions keep their meaning.
- **Motion.** **Appearance → Motion style** sets speed and bounce together: Native, Fluid,
  Elastic, Minimal or Reduced motion. **Reduce motion** turns off overshoot, blur and
  slide while keeping every change visible. Animations stay interruptible and stop drawing
  when the island is still.
- **Card material.** **Appearance → Card material** offers OLED black, artwork and app colour,
  translucent, a simulated frosted look and monochrome. The frosted look is a gradient and a
  hairline edge, not a blur of what is behind the island. Text and accent colours are lifted
  to at least 4.5:1 contrast on every material.
- **Built-in tools.** **Live activities → Built-in tools** starts a stopwatch that shows in
  the island, keeps counting with the screen off, after the app restarts and after a reboot,
  and pauses or resets from the expanded card. Turn on **Tap the empty island for tools** to
  see the time, date, battery, next alarm and shortcuts to the stopwatch, timers and alarms.
  It is off by default, because while it is on the empty island takes taps. None of this
  needs a permission or the network.

## Island controls

- **Size and position** groups controls under **Pill and position**, **Music player**
  and **Activity cards**. Under **Activity cards**, turn on **Custom card sizes** to
  use manual widths and apply the pill height and corner settings to cards. The default
  works without adjustment. Position controls still move the entire island.
- **Notification styles by app** is in **Settings → Notifications**. Search by app or package,
  then choose the global style, compact, expanded, app name only, or mute. Muting a card keeps
  that app's live activities. Excluding the app hides both. Global filters and hidden previews
  take priority over overrides.
- **Privacy mode** hides the entire Island, dismisses replies and clears queued messages.
  Add **Andronymic privacy** from the Android Quick Settings tile editor for one-tap access.
  Turn it on before sharing your screen and off when finished. It only affects Andronymic.
  Android's own banners and other apps stay visible.
- **Settings → Replies and switcher** has independent switches for quick replies
  and the activity arrows. **Try a sample reply** opens the editor without contacting anyone.
  **Try two activities** shows a timer and a player so you can try switching.
- **Quick replies** appear when the originating app supports a free-text response and message
  previews are allowed. Expand a message and tap the reply arrow. Check the sender, app and
  message, then type. The up arrow enables when there is text. Only tapping that arrow submits
  a response to the originating app through Android RemoteInput. The close button, screen lock,
  privacy mode or a two-minute timeout discards the draft. Reopen a changed conversation before
  replying. You can also turn off **Quick replies** under **Notifications**.
- **Deliveries and rides** use status updates in notifications. The English fallback recognizes
  common delivery and ride phrases. Numeric progress and milestones come from the source app.
  No GPS or network connection is used. Ordinary status posts expire after two hours at most.
  Ongoing items follow the source notification. Availability depends on the source app.
- **Player content size** sits below **Expanded player** in **Size and position → Music player**.
  Leave it at **Auto · 50%** for screen-based proportions. Slide left for a
  smaller player or right for a larger one. This scales the artwork, text, timeline and
  controls together while keeping the chosen width and full button tap areas.

## New controls and activities

- **Activity switcher** is off by default. Turn it on for the ‹ 1 / 2 › row under expanded
  cards when multiple activities are running. The count is a label. You can always swipe
  sideways or use TalkBack. **Live activities → Activity count bubble** controls the compact
  count separately. Pinning remains available through a gesture or TalkBack. Calls take priority.
- **Music player** offers shuffle, repeat and favorite when the session supplies those actions.
  When you switch music apps, the island follows the playing session as the old one pauses.
  You can still select a paused player without a track update switching it back.
  Tapping a player like Spotify that provides no session shortcut opens its launcher entry.
  You can display the audio route, set a paused-player timeout, adjust artwork corners and
  tint, or enable the battery-saving waveform. This mode stops waveform motion and updates
  the expanded timeline once a second. It also activates in Android power-saving mode.
- **Live activities → Activity rules by app** lets you keep one app's music while hiding
  its downloads or turning off English status recognition. App exclusions and global switches
  take priority. Calendar countdowns, scores, flight and train updates, and Bluetooth battery
  cards depend on compatible notifications. Hotspot and recording cards require a recognized
  ongoing system notification. Charging estimates appear only when Android supplies one.
- **Diagnostics** shows the accessibility overlay, notification listener and music sessions
  separately. If Android delays access to music, Andronymic retries automatically. You can
  also tap **Reconnect notifications and music** while a track is playing. Opt in to see
  the latest decision per app, held in memory for up to 64 apps without message text or
  artwork. Locking the screen, turning the feature off or clearing decisions erases them.
- **Privacy** adds a daily schedule that can span midnight. Manual Privacy mode stays in
  effect when the schedule ends. **Controls and haptics** includes Game mode, optional
  landscape display, full-screen behavior, configurable tap, double-tap and hold gestures.
- **Appearance** controls animation speed, spring intensity, glow and shadow.
  **Profiles and transfer** saves up to 20 named setups or transfers settings in a JSON file
  using Android's file picker. Files can contain package names and per-app preferences.
  Applying one replaces customization settings after confirmation. It leaves Android grants,
  the master switch, manual Privacy mode, Game mode and diagnostics unchanged.

## Everyday use

- Tap a live activity to open it. Hold or pull down to expand. Swipe up to close.
- Swipe horizontally to switch activities. Drag a supported player's timeline to seek.
- Swipe up on a message card to dismiss it from Andronymic only. Tap to open the original notification.
- Choose **Off**, **Important**, **Smart** or **All** for message cards. Smart is the fresh-install default. It keeps regular alerts
  compact and expands high-importance alerts. All still filters quiet, suspended, secret and
  DND-suppressed alerts. Android can show its own heads-up banner independently.
- One card is shown at a time with up to three waiting. **+2** before a title means two
  other conversations are waiting. Matching shortcuts or notification keys update in place.
  Repeated content does not extend the timer. After unlock or a listener reconnection,
  ongoing activities can return without replaying earlier messages.
- Exclude individual launcher apps, hide sender and message previews, or turn off individual
  live activities and system events. Alert duration and panel auto-collapse are separate.
- The lock-screen option defaults to off. When enabled it draws only an empty pill with no
  touch target. Live content is cleared while locked. The island hides when the screen is off.
- Screenshots and screen recordings can include the visible Island. Turn off **Show sender and
  message** under **Settings → Notifications** to hide chat text and sender details before sharing.

## Android 10 and 11

Andronymic runs on Android 10 and later. Android 12 and later behave as before. On Android 10
and 11, a few features use the older platform equivalents:

- Entry and exit animations fade and scale without the blur.
- The camera is fitted to its reported bounds rather than its exact outline.
- Haptics use the phone's own effects on Android 11 and a short pulse on Android 10.
- The orange call indicator follows the phone call state.
- Quick replies use the same reply actions as Android's notification shade. Android 10 and 11
  can't report whether a reply action opens the app, so a few apps may open instead of replying.
- Some Android 10 and 11 dialers don't mark an ongoing call as a call. The island then shows
  the call duration as a timer card. Incoming calls still show the call card.
- On Android 10 the reply editor can't opt out of content capture. Its window stays secure.

## Indicators and haptics

- Orange indicates a reported microphone recording or an established, unmuted cellular call.
  A busy built-in camera takes priority in green. A green phone icon represents a call.
  Choose a square microphone indicator or disable both indicators under **Settings → Privacy**.
- Andronymic uses Android audio status and camera availability callbacks while the overlay is enabled,
  unlocked and visible. It never opens a microphone or camera. Availability can change for
  other reasons and some phones restrict recording status. Rely on Android’s own privacy indicators.
- Under **Controls and haptics**, test the long-press effect or turn off all Andronymic feedback. System event
  vibrations have a separate switch and are suppressed in Silent and Do Not Disturb.
  Sensor changes and message arrivals never trigger extra vibration.

## Build and check

Use JDK 21, Android SDK Platform 37.0, Build Tools 37.0.0 and Linux with Bash and zip.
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
bash gradlew :app:lintStandardPhoneTest :app:assembleStandardPhoneTest :app:assembleAdvancedPhoneTest :smoke:assembleDebug
```

Pushes to `android10-support` run the core regression tests, which include the privacy
checks in `scripts/CheckPrivacy.java`, Android Lint and a release build. The build job
verifies the APK signature, minimum SDK 29 and the exact permission list, and writes
SHA-256 checksums. Pull requests run the core tests. On other branches, include
`[build-apk]` in the head commit message to build and lint. The hosted runner uses a
temporary test signing key.

For the device smoke test, use an unlocked test phone with both grants, **All** notification mode,
quick replies on, the activity switcher off, no demo playing and Do Not Disturb off. The fixture posts a timer and message, checks swipe, duplicate and tap
behavior, then temporarily changes and restores the ringer. Use a test device.

```sh
adb install -r app/build/outputs/apk/phoneTest/app-phoneTest.apk
adb install -r -g smoke/build/outputs/apk/debug/smoke-debug.apk
adb shell am instrument -w dev.island.fixture/dev.island.fixture.IslandSmoke
```

Manual checks should include real player and messaging apps, unusual camera outlines,
large fonts and OEM full-screen behavior. The emulator fixture uses synthetic notifications
and a local reply receiver.

Include `[device-test]` in a push commit message to run the smoke test on fresh Android 10,
11 and 14 emulators in Actions after building. You can also start the workflow by hand and
choose the API levels. The test job also checks that the home and customization
screens open, checks setup progression and saves screenshots separately. Only the test fixture
has capture permissions. In CI it uses virtual devices to check indicator priority and clearing
without reading or saving sensor data. The test also switches between two Android media
sessions in both callback orders, checks the activity count and verifies playback changes
after reconnecting the listener. It covers accessibility activation, sleep and wake, width
adjustments, screenshots and screen recording. To target the separate Preview install on
a disposable emulator, add `-e preview true` alongside `-e virtualSensors true` in the
instrumentation command.
Add `[full-audit]` alongside `[device-test]` to exercise the same APK on Android 12 and 16 as well.
The walkthrough also starts, checks and resets the built-in stopwatch.
The guided permission steps and video capture are tested on Android 14. The script is for disposable CI emulators only.
