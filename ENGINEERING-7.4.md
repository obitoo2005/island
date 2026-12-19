# Andronymic 7.4.0 engineering handover

Branch `android10-support` • version code 70400 • Android 10 and up • test builds only

## Audit and changes

The remote branch matched the reported 7.3.0 head 761020c. Baseline core tests passed. The source already had the 7.0.3 dimension formulas, separate touch and drawing windows, listener ranking and wake reconciliation, a lock state machine, optional fixed Shizuku reader, flavor-specific permissions, local profiles, media sessions and three timers. The prior report's repeated runs were on older code. Its API 32 text probe did not exercise the coordinate path. Both are treated separately here.

| Commit | Change |
|---|---|
| a40fa86 | Version, 12L window enumeration with visible node text and bounds in the disposable fixture, Advanced runtime grant and revocation cycles |
| af53e28 | Package-scoped wallet recognition, regional wording, explicit states and original badge shapes |
| 056583e | Preview catalogue, audio layouts, waveform presets, compact and expanded visual changes, bounded lyric work |
| 76fc7d3 | Late screen-off handling, caller lookup and photos, source action checks, optional signals, Studio screenshot flow |
| 06770bc | Dual timer alarm paths, clock rebasing, timer restart and malformed state handling |
| 4555575 | Camera-mode refresh, compact and expanded alignment previews, turn directions and condition symbols |
| b2c4448 | Wallet privacy, Urdu code masking, online lyric cache invalidation and privacy tests |
| 6674ee0 | Check current Android post before ignoring stale removals, reacquire compact bounds, ten separate 31 recovery invocations |
| e2441b5 | Optional semantic Mark as read button and TalkBack action with single-use revalidation, suppression of wallet short previews on API 36 |
| bc6d05e | Instrument semantic read delivery, verify setup grant, find actual Pause glyph and opt into lock preview on Android 14 |

## Completion and evidence matrix

Files below are Java class names under app/src/main/java/dev/island, including events and ui. Advanced classes live under app/src/advanced/java/dev/island. Unless specified, support starts at API 29. Overlay rows require the enabled accessibility service. Listener rows additionally require notification access. “Core” means automated logic or source checks. “Fixture” means emulator activity using synthetic inputs. “Source” means reviewed implementation without an end-to-end result.

| Requirement | Status and source | Evidence and boundary |
|---|---|---|
| Geometry, motion, camera | Preserved PillBounds, PlayerLayout, Spring, OverlayOrigin. SettingsActivity refreshes modes, offset precision and simulated compact/expanded placement | Core 96,228 device/preset combinations, 272,160 positions, 50,400 player layouts, 29,694 small cards and 150,000 compact layouts. 1,890 newly reachable placements relative to 7.0.3. No physical 7.0.2 image overlay comparison. OEM clipping, display zoom, rotation and fold transitions still need hardware |
| Listener recovery | IslandListener, AlertQueue, IslandService, KeyguardSettle. Drop private material, restore ongoing items and check exact pending post times on a late OFF. Missing ranks wait for delivery. Check a superseded removal against the active notification | Core 100,000 mixed operations plus fixture sleep, draft removal, listener revocation, reconnect and fresh post. No claim of exhaustive event order coverage or force-stop recovery |
| Lock and unlock | LockMotif, IslandRenderer, Glyphs, IslandView. Lock screen display separately opt-in. Generic shackle or fresh permitted method after user presence, duration and motion controls, alert priority | Core 263,812 lock and 110 method checks. Simulated face visible. Real wake screenshots below. PIN, unsuccessful biometrics, AOD, timing and flicker on hardware unverified |
| Shizuku | Advanced, ShizukuLink, UnlockReader. Installation, server, permission independent of toggle, reader and recent signal status, unsupported state and setup help | Only the bounded unlock reader uses two fixed commands. Android 10 uses ADB setup, 11+ can use wireless debugging. Missing binder, denied, old server or absent OEM evidence yields generic unlock. No live server tested. Route, power and display APIs already available. No reliable cross-OEM signal established to justify extra privileged recording, hotspot or fullscreen queries |
| Calls | IslandListener, CallerDetails, OptionalEvents, IslandView. Notification category/style, supplied controls, lookup URI, contact photo, phone transition and matching recent call direction | Source and permission checks. Names, SIM, missed, completed duration, VoIP and actions depend on exposed metadata. No InCallService role, guaranteed caller identity, private conference, mute or hold state. Live telephony untested |
| Wallet | WalletState, Redaction, IslandListener, Glyphs. Google, Samsung, JazzCash, Easypaisa, SadaPay, NayaPay, HBL and international packages. Open, ready, processing, successful, received, refunded, pending, failed, cancelled, action, contactless, transit and key wording | Core 38 wallet and 194 redaction checks, two Studio states. English and selected Urdu/Roman Urdu only. Default amount masking, generic protected messages, no payment controls. Open requires a notice. NFC, package match and text cannot authenticate a transaction. No real banking samples verified |
| Alerts, priorities, actions | AlertQueue, IslandListener, DirectReply, ReplyGuard, FocusHistory. Group by conversation, rank and source before text, validate remote input and reject mismatched action creators | Core and fixture changed buttons, swipe, tap, queued messages, reply, media and preview priority. Mark as read accepts a same-package, same-user semantic broadcast on API 31+ after fresh post validation. Earlier versions cannot verify broadcast type via the same public API. No guarantee every payment, call, charge and navigation overlap has been exercised |
| Music | MediaWatch, PlayerLayout, IslandView, Samples. Artwork and vinyl plus minimal, lyrics-first, podcast and audiobook variants, progress, seek, media switching and decorative waves | Fixture two players, recovery and sample player. No audio capture or genuine spectrum. Route data varies. Artwork fades and all variants under extreme text scale need visual checks |
| Lyrics | LyricsStore, Lyrics, OnlineLyrics, Https. Local LRC, optional LRCLIB matching, search, choose/import, plain fallback and cache controls. Ignore stale work after clear and avoid demo requests | Core 8,646 checks. Network errors, wrong track, instrumental, offline and provider behavior need end-to-end checks. No provider compliance certification |
| Timers | Countdown, Countdowns, Tools, TimerAlarm, IslandService. Three timers, stopwatch, restart, pause, cancel, elapsed clock, stored recovery, alerts and ring. Advanced exact path also schedules independent inexact backup on 31+ | Core 30,025 countdown, 29 multi-timer and 10,025 stopwatch checks. Fixture stopwatch and external timer. No physical Doze, revocation, reboot or process-kill guarantee. Restoration depends on service startup after boot. No direct-boot data reader |
| Studio and settings | Samples, SettingsActivity, SettingsIndex, AdvancedIndex, ProfileSchema. Grouped selector, live previews, profile validation, search and service disclosures | Core 57 samples, 122 shared and 25 Advanced indexed entries. Catalogue is a grouped list, lacks full thumbnail gallery and every state/layout permutation. No complete per-activity appearance editor |
| Coexistence | Editions, EditionNames, IslandService. Standard yields to enabled Advanced service. Use profile export/import for selected settings | Core list checks and side-by-side installation. A crashed service still listed as enabled may leave a gap. Full crash arbitration and cross-edition import remain device checks |

## Signals and permissions

Standard and Advanced share VIBRATE for feedback and POST_NOTIFICATIONS for timer and recovery notices (runtime on 33+). Both require explicit system service setup. Accessibility draws and handles the app's own UI. No window content retrieval in either shipped edition. API 32 window enumeration exists only in the test APK. Navigation, deliveries and rides use source notifications. There is no screen parser for an app that publishes no usable notification.

| Signal | Detection, permission and availability | Evidence and limits |
|---|---|---|
| Ring, vibrate, silent and DND | IslandListener ringer broadcast, SystemEvents interruption filter through listener | Fixture varies with vibrator, DND screenshot. No generic app focus or bedtime API used |
| Audio route, headset, earbuds | HeadphoneConnections audio callbacks, media output and Advanced OptionalEvents | Source. Connection is not proof of active routing. Wireless models and OEM differences need hardware |
| Connectivity | SystemEvents airplane and NFC broadcasts. Advanced Wi-Fi callbacks with ACCESS_NETWORK_STATE. LiveStatus trusted persistent hotspot notice | Source and classifier tests. Mobile generation changes, full transport dashboard and invisible hotspot not covered |
| Bluetooth connections and battery | Advanced BLUETOOTH through 30, BLUETOOTH_CONNECT on 31+, OptionalEvents audio devices and vendor broadcast, LiveStatus battery text | Core and grant tests. No universal watch or separate left, right and case values. USB uses trusted ongoing system notices |
| Electricity and battery | BatteryWatch, SystemEvents and IslandListener sticky power, saver, low, critical, full, unplug, wireless, dock on 33+, estimate where supplied | Core 1,923 checks. Fast label uses advertised maximum power at least 18 W, not measured current. Low-battery system dialog can cover the island |
| Camera and microphone | SensorIndicators availability and recording configuration callbacks including combined state | Virtual camera and mic fixture. No CAMERA or RECORD_AUDIO in release. Busy state can be ambiguous. No claim of detecting every voice recorder or screenshot |
| Screen recording, sharing and casting | Advanced DETECT_SCREEN_RECORDING callback on 35+ for own visibility only. Trusted recording notifications and SystemEvents display callbacks | Source and simulated notice. Own visibility is not global recording state. No universal stop time, duration or cast detector. No projection capture |
| Flashlight, installation and transfer | SystemEvents torch, visible PackageInstaller sessions and display events. IslandListener structured progress, Redaction transfer channels, optional Advanced aggregate inbound TrafficStats in expanded progress | Core and fixture determinate/unknown progress. App visibility limits installation coverage. Includes matching Quick Share, file transfer, download and upload progress. No per-app bandwidth attribution, generic extraction or universal completion confirmation |
| Navigation, delivery, rides, flights, trains, calendar and sport | Journey, LiveStatus and IslandListener use notification categories, explicit wording and expiry. English and selected Urdu turn arrows | Core and fixture. No continuous GPS, calendar access, universal ETA or reading protected application UI |
| System update, USB, stream, voice and steps | Five independently selectable activities in ActivityRules and LiveStatus. Require ongoing system notice, YouTube/Twitch live wording, Discord voice or Fit/Samsung Health step count | Core synthetic tests. No motion sensor, general gaming detector, private pairing, smart home, discovery or tracking feed |
| Calling | Advanced READ_PHONE_STATE for transitions, READ_CONTACTS for individual lookup and READ_CALL_LOG for recent details | Runtime grant cycles only. No history upload. Restricted grants may be unavailable through some installers |
| Weather and lyrics | Advanced INTERNET via Https for LRCLIB and Open-Meteo services only. Optional ACCESS_COARSE_LOCATION for one approximate lookup or manual city. Weather caches conditions and checks stale responses | Source and privacy checks. Track metadata or selected place goes to the corresponding provider only when enabled. No background location permission. No verified severe-alert provider |
| Exact timer | Advanced SCHEDULE_EXACT_ALARM special access on 31+, best effort when denied | Source and clock tests. No blanket wake guarantee |
| Biometric motif | Advanced moe.shizuku.manager.permission.API_V23 merged by library, explicit opt-in and server permission | Static allowlist and synthetic unlock signal checks. No biometric data or arbitrary shell input |

Privacy checks review two base permissions, ten optional Android permissions and the merged Shizuku permission. No additional provider, runtime SDK or privilege was added. Profile import uses a preference allowlist. Notification recognition remains an imperfect local text filter. Keep private previews disabled for sensitive apps.

## Independent reference inspection

Compared [Dynamic-island- 1.7.4](https://github.com/Akira9021/Dynamic-island-/tree/ed882f03d15cb00fa6375febb97a0269c8af7a76) at ed882f03d15cb00fa6375febb97a0269c8af7a76, including implementation and manifests. No assets or code imported.

| Reference implementation | Andronymic comparison |
|---|---|
| Compact.kt, IslandSurface, SizeScreen and SettingsPreview.kt | Compose height, active extra space and camera gap versus retained native Canvas cutout fitting, separate input window, frame-driven spring and grouped live Studio. Different geometry and animation. No comparative speed benchmark |
| MediaMonitor.kt, LyricsRepo.kt, CallMonitor.kt | Both use platform signals. Andronymic has selectable media layouts, local LRC, optional search and lookup. Provider, route, dual SIM and full call-state parity unproven |
| PaymentRules.kt, PayMonitor.kt, PayScreen.kt | Reference includes NFC and wallet app context plus amount normalization. Andronymic uses notifications from known packages, hides amounts by default and requires explicit completion wording |
| NavScreen.kt and accessibility_config.xml | Reference can retrieve window content. Both editions here limit activities to public signals and notifications, with fewer app-specific details |
| FaceLogReader.kt and FaceSourceService.kt | Reference filters a binary signal stream by process/user. Here only fixed bounded operations and fresh signals can select a motif. Generic closed/open lock remains independent of Shizuku |
| HotspotMonitor.kt, HeadsetBatteryTracker.kt, NetworkRateMonitor.kt | Reference has dedicated tracking and transmit/receive rates. Here trusted notices and optional Bluetooth events have narrower coverage, with aggregate receive only during expanded progress |
| Manifest and build configuration | Reference minimum 26 and broader activity, wake, call and installation permissions. Here minimum 29, no call answering privilege, no screen/audio capture, optional network and phone permissions confined to Advanced |

## Test record

Reproduce with `bash scripts/test-core.sh` and the Android workflow in .github/workflows/astra.yml. The smoke package is for wiped emulators only. It has separate capabilities that are not packaged in either phone APK. Standard and the smoke source also compiled independently against API 36 locally. CI compiles both editions against 37. No API 37 emulator result.

| Run | Outcomes and investigations |
|---|---|
| [50262787664](https://github.com/obitoo2005/island/actions/runs/50262787664) a40fa86 | Core, lint, APK and 29, 30, 31, 33, 35, 36 passed. 32 reached cycle 9 and missed the post after a delayed OFF. 34 rejected injected DOWN during the changing-controls test |
| [50264676989](https://github.com/obitoo2005/island/actions/runs/50264676989) 76fc7d3 | Core, lint, APK and 29, 30, 33, 34, 35, 36 passed. 31 timed out opening the collapsed timer before wake testing. 32 saw a post in the unlock snapshot after a reply, then no accessible card. A delayed removal is a possible explanation, not a confirmed callback trace |
| [50266269379](https://github.com/obitoo2005/island/actions/runs/50266269379) 6674ee0 | Core, lint, APK, 29, 30, 31, 32, 33 and 36 passed. API 31 completed 10 of 10 additional runs with 100 of 100 post-unlock checks. 34 counted background pixels when locating the Pause target. 35 remained on accessibility setup. Subsequent changes locate the actual amber glyph within the touch bounds, configure grants after package registration and verify the enabled service setting |

API 32 replaces the failed root dump with visible nodes from the active or focused app window using UiAutomation. UI labels, bounds, coordinate taps and assertions remain required. The recovery fixture checks interactive, keyguard and device lock state, posts at the first observed unlock and verifies both appearance and removal. It never waits for Andronymic to announce readiness. Ten extra invocations use separate instrumentation processes on the same AVD. The loop exits on the first failed assertion. This is distinct from ten fresh system images.

The Advanced test installs alongside Standard, checks initial grant state and uses the Android package manager to grant, revoke, grant and revoke phone, contacts, log, coarse location and, on 31+, Bluetooth access. It checks the grant bit, relaunch and crash buffer. This is not a user-dialog denial test, a restricted-installer test or proof that a connected device, contact query, recorder, network provider or Shizuku server delivered data. Most overlay interactions exercise Standard.

## Visual and performance review

In run 50264676989 on API 34, narrow, wide and reset held the compact artwork and waveform inside the pill. Expanded player showed progress, three transport controls and a secondary row. Artist text ellipsized and the floating card covered part of Settings. Silent and DND shared the overlay with distinct red and purple motifs. The timer showed amber, payment processing blue and completion green with a masked amount. Simulated face was green. Real lock and wake captures showed an idle pill with the default lock display setting. The API 31 low-battery dialog in the first run obscured the critical battery event. No screenshot establishes biometric authentication, smooth animation, text fit at all font sizes or a real transaction.

Motion remains driven by Choreographer when springs are active. IslandView schedules changing media content at 50 ms plus dispatch and frame alignment, with slower updates in power-saving modes. Five-second steady playback windows measure content refresh. They cannot measure the maximum transition refresh rate. In the second run API 34 reported 76 frames, 67 janky by the newer metric and zero legacy, p50 16 ms, p99 17 ms, idle zero frames and PSS 55,093 KiB. Different frame-deadline accounting, software rendering and scheduling are plausible contributors. Aggregate histograms alone cannot attribute missed deadlines. A zero-frame interval has no meaningful percentile. No physical high-refresh display, battery drain, latency, CPU, active heap or long-session stability result is available.

In run 50266269379 the API 32 screenshots now show both compact and expanded media plus separate silent and DND indicators. Wake still showed the idle pill. Playback yielded 80 frames and 43 newer versus 0 legacy janky frames with p50 and p99 both 16 ms. API 31 showed 79 frames, 28 versus 0, 6 and 16 ms, idle zero and PSS 59,464 KiB.

## Final candidate evidence

[Run 50268361179](https://github.com/obitoo2005/island/actions/runs/50268361179) tested [bc6d05e21cd096f424ed1fe00711c00c720163c4](https://github.com/obitoo2005/island/commit/bc6d05e21cd096f424ed1fe00711c00c720163c4). This report is a subsequent documentation-only change. Use this specific run for both APKs. No release or tag was created.

Core, both flavor lint tasks and the APK verification job passed. Lint still reports warnings including static context references, SDK and resource use and the shared exact-alarm call. Standard returns false for exact scheduling. Advanced checks its switch and canScheduleExactAlarms on API 31+, and TimerAlarm handles withdrawal. This was not a warning-free build.

The fixture validates source Mark as read delivery and card dismissal from API 31, with guard tests for replacement, denial and reuse. It accepts semantic broadcasts only. On narrow cards the additional touch button can be omitted to preserve text and reply space, with the accessibility action retained. The short Android 16 field goes through the sensitive-text filter and is suppressed for known payment packages and disabled previews.

On API 34 the test explicitly enabled anonymous lock display and the stock swipe keyguard. keyguard.txt confirmed showing=true and occluded=false. The lock-screen.png image shows the closed white padlock without notification text. The unlock-motif.png frame around 0.4 seconds after requesting dismissal still shows a closed shackle. This does not establish the opening transition or its final fade. Studio captures show a green simulated face symbol, amber countdown ring, audiobook artwork and wave bars, blue processing and green completion with the amount hidden. The player has visible controls and a truncated artist label. On API 29 the music pill was close to the top edge. API 30 showed an expanded player and the Advanced launch screen with the switch off. None of these proves optical alignment against a physical camera.

The numbers below are from each job's performance-api file. Janky counts are out of the player frames in the same row. A dash means the image did not provide a separate legacy count. PSS was sampled after the idle interval. Size growth from the reported 7.3.0 artifacts was 17,692 bytes Standard and 21,616 bytes Advanced.

| Android | API | Job | Player frames / 5 s | Janky / legacy | p50 / p99 ms | Idle frames / 5 s | Idle PSS KiB |
|---|---|---|---:|---:|---:|---:|---:|
| 10 | 29 | Pass | 80 | 0 / — | 5 / 8 | 0 | 66427 |
| 11 | 30 | Pass | 80 | 0 / — | 5 / 7 | 0 | 74404 |
| 12 | 31 | Pass | 76 | 29 / 0 | 6 / 16 | 0 | 56271 |
| 12L | 32 | Pass | 76 | 55 / 0 | 16 / 19 | 0 | 61842 |
| 13 | 33 | Pass | 76 | 75 / 0 | 16 / 16 | 0 | 55230 |
| 14 | 34 | Pass | 78 | 72 / 0 | 16 / 16 | 0 | 56328 |
| 15 | 35 | Pass | 76 | 70 / 0 | 16 / 17 | 0 | 44429 |
| 16 | 36 | Pass | 76 | 61 / 0 | 16 / 16 | 0 | 44943 |

All eleven jobs passed. The API 31 full smoke sequence passed, followed by ten consecutive runs of ten successful wake, fresh message and removal cycles on one emulator. I checked all ten recovery result files. This is 100 of 100 in the additional series. The newer jank counts remain high, particularly API 33. Zero legacy jank and zero idle frames should not be interpreted as proof of smoothness.

GitHub lists emulator artifact expiry on 25 December 2026. See [API 31 recovery files](https://github.com/obitoo2005/island/actions/runs/50268361179/artifacts/17215015584), [API 32 screens](https://github.com/obitoo2005/island/actions/runs/50268361179/artifacts/17213802614) and [API 34 screenshots and recording](https://github.com/obitoo2005/island/actions/runs/50268361179/artifacts/17213923320). Other API captures and performance files are in the same run.

## Verified package delivery

[Download both APKs and SHA256SUMS](https://github.com/obitoo2005/island/actions/runs/50268361179/artifacts/17213128888) from [run 50268361179](https://github.com/obitoo2005/island/actions/runs/50268361179) for commit bc6d05e21cd096f424ed1fe00711c00c720163c4. GitHub lists artifact expiry on 18 March 2027. Sign in to GitHub and extract the ZIP. I checked both downloaded files with sha256sum, apksigner and aapt. Both use minimum 29, compile and target 37. The exact manifest permissions are listed above. Neither APK is the instrumentation fixture.

| APK | Application ID | Bytes | File SHA-256 |
|---|---|---:|---|
| Andronymic-7.4.0.apk | dev.island.astra | 397,459 | 5f73248058a67ad222e35e880fb1f5eb06ac05a5735a5d6ea88dadf2f947e565 |
| Andronymic-Advanced-7.4.0.apk | dev.island.astra.advanced | 468,007 | 8168f024db83a641a6be0dd3ded9c71f3ec28d89a65f82dc7f368b050ec4bb96 |

Both passed v2 signature verification. The temporary signer SHA-256 is `acfa62f696e107cc9a335353ac652caca031a0891dd2792bf7bfea32335df2ef`. The downloaded 7.3.0 builds used `6bb515b80f976e9e16da8a00a425be38ae9fc3f293229ca269812b669a2815a7`. No original key was available in the authorized workspace or configured repository secrets. Another CI run can produce a different key despite identical source.

1. In the existing edition use **Export settings** and save the JSON privately outside app storage. It can include app names. Grants, artwork and messages are excluded. Back up local lyrics separately.
2. For a fresh installation open the desired APK in the system installer. For an upgrade first compare the installed and downloaded certificates. Only use in-place update for the same package and matching key. With the verified 7.3.0 pair, keep the old installation while trying the other package, or remove the old matching package after backup. Uninstall erases app data.
3. Use **Import settings**, check your rules and grant accessibility and notification access to the chosen build. Re-select any local folder. Grant additional access individually. Install both only to test coexistence.
4. For future builds put the original keystore as base64 and its credentials in the repository's private Actions secrets named ANDRONYMIC_KEYSTORE_BASE64, ANDRONYMIC_KEYSTORE_PASSWORD, ANDRONYMIC_KEY_ALIAS and ANDRONYMIC_KEY_PASSWORD. Keep an encrypted offline backup. Do not send credentials in chat or commit them. Verify the resulting fingerprint before upgrading. A new permanent key can establish continuity only from its own first installation.

## Device checklist

Run separately on each Android 12 phone and the Android 15 device. Record model, OS/build, edition, refresh mode, permission state, expected versus actual result and reproduction count. Use synthetic personal data and hide sensitive content in evidence.

- [ ] Fresh setup, matching-key upgrade where available, export and reimport, corrupt import, app restart and reboot. Verify unrequested features stay off.
- [ ] Deny, allow, revoke during use and re-enable each optional grant. Remove and restore listener and accessibility independently. Check across service restart, low memory and power restrictions.
- [ ] Auto, beside and below camera, maximum upward and downward travel, both horizontal extremes, numeric and 0.1 dp nudges. Check compact and expanded taps at center and edges, independent resets, rotation, display zoom, large type, RTL, emoji and long labels.
- [ ] Run ten rapid lock/unlock cycles per method. Send distinct messages before sleep, while locked and immediately on unlock. Expect one fresh card and no replay or draft. Repeat during media, countdown and incoming call. Wake without unlocking and check AOD.
- [ ] Enable lock display explicitly. Check closed shackle, generic PIN/pattern, face and fingerprint, failed authentication, reduced motion and all durations. Confirm no success until unlocked and no private lock content.
- [ ] Check Shizuku absent, stopped, denied, granted, restarted and revoked. Confirm dashboard state and generic fallback. Check no reader left running after unlock.
- [ ] Use known, unknown, incoming, outgoing, missed, dual-SIM and VoIP calls. Check photo, elapsed time, routing and supplied controls. Revoke contacts and call log during a call.
- [ ] Check existing non-sensitive banking notices, cancelled, pending and promotional wording, masked amounts and codes. Opening a wallet or enabling NFC alone must never show success. Do not initiate transactions for testing.
- [ ] Test music, podcast and audiobook, two players, missing art, route changes and seeking. Check local LRC, synced and plain lyrics, incorrect match replacement, network loss, instrumental tracks and cache clearing. Verify city lookup, one-shot location denial and clearing weather.
- [ ] Combine media, timer, call, navigation, payment and charge with an expanded card and Studio. Verify priority, source action, dismiss, reply target and restoration without duplicates.
- [ ] Run three timers, pause, restart and cancel. Compare screen off, idle, process loss, reboot, time edit, timezone change and exact alarm revocation. Verify no duplicate sound, vibration or notification. Check next alarm and ringing/dismissal with the system Clock.
- [ ] Check wireless and wired charging, low and full battery, Wi-Fi, NFC, headset, Bluetooth battery, torch and casting. On Android 15 compare own-app recording with another app and stop sharing.
- [ ] Enable both editions, then disable, stop, revoke and restore Advanced. Confirm a single visible island and correct touch window. Check notification shade, keyboard, fullscreen, split screen and other accessibility tools.
- [ ] Test 60 Hz and every higher supported mode including 90/120/144/165 Hz where available. Record frame timelines, response latency, CPU, memory before and after playback, overnight battery and missed alerts with normal OEM restrictions.
