# Andronymic · interface inventory

Audited on android10-support at 772e36c before the Silk migration. The lists below record source coverage, not device test results.

## Entry points and actions

| Destination | Existing capabilities to retain |
| --- | --- |
| Main | Enable and disable, idle pill, both service grants, optional notification permission, reconnect, illustrated guidance, setup status, samples, gestures, preview intent, edition conflicts, scheduled and sharing privacy |
| About | Installed version, build, Android version, access and privacy explanations |
| Settings | Search and reveal, per-app exclusions, alert styles, activity rules, notification mode, switches, single choice dialogs, time pickers, granular size editors, reset and preview actions |
| Player and activity cards | Independent compact, banner, music, player, expanded and idle widths, compact and banner heights, offset, alignment, exact tenths, automatic and percentage values, separate lock sizing, lyrics folder, gestures and media controls |
| Live activities | Per-kind toggles, payment redaction, device events, stopwatch, timers, timer cancellation, alarms and per-app selection |
| Profiles and transfer | Save, apply, rename or delete local profiles as supported, import, validation, confirmation, export |
| Preview studio | 57 simulated activities, fit controls, start, switch, stop and reset |
| Diagnostics | Service state, permission handoff, reconnect, per-app decision explanations and clearing |
| Activity panels | Unlocked private pages, live progress, travel, custom rules, idle tools, battery, notification actions, promoted updates |
| Notification center | Search active notifications and apply authorized actions |
| Quick controls | System panels, reorder, add or remove controls |
| Media sessions | Refresh, follow or pin sessions, available transport, seek and speed actions |
| Battery and accessories | Refresh reports, device and accessory details |
| Rules and appearance | Rule filters, per-kind styling, prioritization, matching, durations, expansion, simulation and artwork transitions |
| Automatic profiles | Selection, conditions, schedules, restore and undo |
| Advanced | Exact timers, Wi-Fi, Bluetooth, phone, contact and call-log options, connection diagnostics, capture safeguards, Shizuku setup and unlock motifs, weather and online lyrics |
| Outside the app | Preserve overlay, indicator placement, event services, private tile, keyboard replies and lock motifs unchanged |

## Indexed controls by original route

### Notifications

Show sender and message · Card duration · Count messages in a conversation · Notification styles · Quick replies

### Replies

Quick replies · Try a sample reply · Activity switcher · Try two activities

### Sizing

Reset · Reset all widths · Reset size and position

### Activities

Tap the empty island for tools · Activity count bubble · Activity rules by app · Notification updates · System events · Charging · Show estimated full charge time · Ringer changes · Headphones · Do Not Disturb · Low and critical battery · Fully charged · Unplugged · Battery Saver · Flashlight · Airplane mode · NFC · Call ended, with its length · Recording stopped · App installs and updates · Screen casting and external displays · Payments and codes · Show payments with a card · Show amounts in payments · Hide one-time codes and card numbers · Built-in tools · Reset stopwatch · Start a timer · Cancel · Open Clock timers · Vibrate when a timer ends · Play a sound when a timer ends · Post a notification when a timer ends

### Privacy

Privacy mode · Hide on a schedule · Microphone and camera indicators · Use a square for the microphone · Show pill on lock screen · Lock and unlock · Padlock on the lock screen · Unlock animation · Unlock animation length · Browse simulated activities · Lock-screen island width · Lock-screen island height · Preview locked island · Preview unlocked island · Stop preview · Reset lock-screen dimensions

### Controls

Haptic feedback · Vibrate for charging and ringer changes · Auto-collapse · Pill gestures · Tap · Touch and hold · Double tap · Reverse horizontal swipes · Display · Show in landscape · Full-screen apps and games · Game mode

### Pill

Height · Expanded corners · Position · Camera alignment · Simulate compact alignment · Simulate expanded alignment · Stop preview · Reset position

### Player

Player content size · Playback · Keep paused players · Show extra player controls · Show audio output · Battery-saving waveform · Tint player with album colors · Artwork corners · Player layout · Decorative waveform · Vinyl artwork · Pick a sample · Reset preview · Stop preview · Browse simulated activities · Adjust while previewing · Lyrics from a folder · Choose lyrics folder · Stop using this folder

### Cards

Custom card sizes · Messages, calls and activities · Preview message · Preview call · Preview music · Stop preview · Charging and headphones · Preview charging · Preview headphones

### Studio

Pick a sample · Reset preview · Stop preview · Browse simulated activities · Adjust while previewing

### Diagnostics

Open Android settings · Reconnect notifications and music · Why didn’t it show? · Remember recent decisions · Choose an app · Clear decisions · Pick a sample · Reset preview · Stop preview · Browse simulated activities · Adjust while previewing

### Appearance

Auto appearance · Motion · Animation speed · Spring intensity · Reduce motion · Effects · Card material · Accent glow · Soft shadow · Tint player with album colors · Artwork corners

### Advanced · Activities

Exact timer alarms · Open alarm access

### Advanced · Privacy

Optional permissions · Device download speed · Wi-Fi banners · Bluetooth audio banners · Time calls with Android\'s call state · Caller names and photos · Missed and finished call details · Andronymic in recording · Check permissions again · Face and fingerprint unlock motifs · Ask Shizuku again · Shizuku status · How to start Shizuku · Weather on the at-a-glance card · Use Fahrenheit · Choose a city · Use my approximate location once · Forget this place

### Advanced · Player

Find lyrics online · Use plain lyrics when timed ones aren\'t available · Keep found lyrics on this phone · Search for a song\'s lyrics · Use an LRC file for a song

## Additional dynamic entries

**motion_styles** — Native · Fluid · Elastic · Minimal · Reduced motion · Custom

**materials** — OLED black · Artwork and app colour · Translucent · Frosted look (simulated) · Monochrome

**camera_modes** — Auto · Beside the camera · Below the status bar

**preview_names** — Compact message · Expanded message · Incoming call · Timer · Music · Navigation · Food delivery · Download · Charging · Headphones · Ringer · Calendar · Live score · Flight · Train · Bluetooth battery · Hotspot · Screen recording · Two activities · Activity stack · Do Not Disturb · Low battery · Flashlight · Airplane mode · Lock screen padlock · Unlock · Face unlock (Shizuku) · Fingerprint unlock (Shizuku) · Payment (amount hidden) · Call ended · File transfer · Timer done · Payment pending · Payment failed · Refund · Silent · Sound on · Fully charged · Wi-Fi · NFC · Weather · Missed call · Recording stopped · Payment complete · Payment processing · Payment cancelled · Payment needs action · Payment ready · Contactless payment · Transit card · Digital key · Wallet opened · Vinyl · Minimal · Lyrics first · Podcast · Audiobook

**sample_tracks** — Evening Walk · Golden Hour · Night Drive

**player_designs** — Classic · Minimal · Lyrics first · Podcast · Audiobook

**wave_designs** — Bars · Dots · Dense · Ripple · Mirror

**studio_groups** — Lock and unlock · Music and spoken audio · Payments and wallet · Calls and messages · Sound and power · Connectivity and accessories · Journeys and live updates · Timers and simultaneous activities

**unlock_lengths** — Short · Standard · Long

**profile_actions** — Load · Replace with current setup · Delete

**screen_titles** — Customize · Notifications · Size and position · Live activities · Privacy · Controls and haptics · Pill and position · Music player · Activity cards · Preview studio · Diagnostics · Appearance · Profiles and transfer · Replies and switcher

**notification_modes** — Off · Important · Smart · All

**notification_hints** — Live activities stay on. Message cards are hidden. · Only high-importance alerts open a card. · High-importance alerts open a card. Regular alerts stay compact. · Show a card for every eligible alert. Silent channels and Do Not Disturb stay quiet.

**style_options** — Use global settings · Always compact · Expanded card · App name only · Mute message cards

**kinds** — Calls · Music and video · Timers and alarms · Navigation · Deliveries and rides · Downloads and progress · Other ongoing activities · Calendar countdowns · Live scores · Flights and trains · Hotspot · Screen recording · Bluetooth battery · Voice chat · Live streaming · Step counts · System updates · USB connections · Recognize status text

**gesture_options** — Open app · Expand · Next activity · Pin or unpin · Play or pause · Activity panels · Notification center · Quick controls · Media sessions · Battery and accessories

**double_options** — Off · Expand · Next activity · Pin or unpin · Play or pause · Open app · Notification center · Quick controls · Media sessions · Battery and accessories

**fullscreen_modes** — Keep visible · Hide the idle pill · Hide the island

**preset_names** — Compact · Balanced · Immersive

**speed_names** — Relaxed · Standard · Quick · Instant

**bounce_names** — None · Gentle · Standard · Lively

**corners** — Square · Soft · Rounded · Circle

**linger_options** — Hide immediately · 30 seconds · 1 minute · 3 minutes · 5 minutes · 15 minutes · 30 minutes

**diagnostics_reasons** — Eligible for display · Waiting behind another conversation · Repeated content · Message cards are muted · Quiet channel or below the importance threshold · Suppressed by Do Not Disturb · Excluded app · Hidden by Android privacy settings · No compatible card for this post · Activity disabled · Display time elapsed · Showing the app name only · Unreadable notification · Covered by sample activities
