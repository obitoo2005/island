#!/usr/bin/env bash
set -euo pipefail
# Use only the disposable, wiped AVD created for this job.
test "${GITHUB_ACTIONS:-}" = true
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
export ANDROID_USER_HOME="$HOME/.android"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
api="${DEVICE_API:-34}"
version="${VERSION:-$(sed -n "s/^ *versionName '\(.*\)'/\1/p" app/build.gradle)}"
code="$(sed -n 's/^ *versionCode \([0-9]*\).*/\1/p' app/build.gradle)"
test -n "$version" && test -n "$code"
case "$api" in
  29|30|31|33|34) variants=(default google_apis) ;;
  32) variants=(google_apis) ;;
  35|36) variants=(google_apis default) ;;
  *) echo "Unsupported emulator API $api"; exit 1 ;;
esac
image=""
for variant in "${variants[@]}"; do
  candidate="system-images;android-$api;$variant;x86_64"
  for attempt in 1 2; do
    echo "Provisioning $candidate, attempt $attempt"
    if [[ -s "$ANDROID_HOME/system-images/android-$api/$variant/x86_64/system.img" ]] ||
        sdkmanager emulator platform-tools "$candidate" >sdk.log 2>&1; then
      image="$candidate"
      break 2
    fi
    tr '\r' '\n' < sdk.log | tail -15
    sleep 3
  done
done
test -n "$image"
echo no | avdmanager create avd -n andronymic_check -k "$image" -d pixel_5 --force -p "$ANDROID_AVD_HOME/andronymic_check.avd"
if [[ ! -f "$ANDROID_AVD_HOME/andronymic_check.ini" ]]; then
  test -s "$ANDROID_AVD_HOME/andronymic_check.avd/config.ini"
  printf 'avd.ini.encoding=UTF-8\npath=%s\ntarget=android-%s\n' "$ANDROID_AVD_HOME/andronymic_check.avd" "$api" >"$ANDROID_AVD_HOME/andronymic_check.ini"
fi
emulator -list-avds
sudo chgrp "$(id -gn)" /dev/kvm
sudo chmod g+rw /dev/kvm
export ANDROID_SERIAL=emulator-5554
emulator -avd andronymic_check -port 5554 -no-snapshot -no-window -no-audio -camera-back emulated -no-boot-anim -gpu swiftshader -wipe-data -accel on > avd.log 2>&1 &
pid=$!
trap 'adb emu kill >/dev/null 2>&1 || true' EXIT
for pass in {1..120}; do
  if ! kill -0 "$pid" 2>/dev/null; then tail -60 avd.log; exit 1; fi
  if [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" = 1 ]]; then break; fi
  sleep 2
done
test "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1
test "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" = "$api"
echo "Booted Android API $api"
# Allow System UI to settle before driving Settings on a fresh image.
adb shell am wait-for-broadcast-idle >/dev/null 2>&1 || sleep 10
adb shell input keyevent 82
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell wm dismiss-keyguard
adb shell svc power stayon true
adb install "Andronymic-$version.apk"
fixture=$(find smoke/build/outputs/apk -name '*.apk' -print -quit)
adb install -g "$fixture"
adb shell am start -W -n dev.island.astra/dev.island.MainActivity
mkdir -p previews
wait_for_screen() {
  for attempt in {1..10}; do
    if [[ "$api" == 32 || "${silk_live:-0}" == 1 ]]; then
      adb shell am instrument -w -e windowText @xml dev.island.fixture/.IslandSmoke |
        sed -n 's/.*\(<hierarchy>.*<\/hierarchy>\).*/\1/p' > view.xml
    else
      adb shell rm -f /sdcard/window.xml
      if adb shell uiautomator dump /sdcard/window.xml 2>&1 | grep -q "null root"; then
        adb shell uiautomator dump --compressed /sdcard/window.xml >/dev/null || true
      fi
      adb exec-out cat /sdcard/window.xml > view.xml || true
    fi
    if test -s view.xml &&
        grep -Fq "$1" view.xml; then
      # Wait for the compositor to present the newly verified view.
      sleep 1
      if [[ -n "${2:-}" ]]; then
        adb exec-out screencap -p > "previews/$2.png"
        test -s "previews/$2.png" || continue
      fi
      return 0
    fi
    if [[ "$attempt" == 4 ]] && grep -q "null root" <(adb shell uiautomator dump /sdcard/probe.xml 2>&1); then
      # Show which accessibility window uiautomator is stuck on. (On API 32 one focus key was
      # tried here before; it did not bring the root back, so it is no longer sent.)
      echo "Null root persists; accessibility windows:"
      # adb joins its arguments into one device shell line, so quote the text for that shell.
      adb shell "am instrument -w -e windowText '$1' dev.island.fixture/.IslandSmoke" || true
    fi
    if [[ "$attempt" == 3 ]]; then
      # Record which window accessibility treats as active, to explain a persistent null root.
      adb shell dumpsys accessibility | grep -iE 'window|active|focus' | cut -c1-240 | head -40 || true
      adb shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp|mTopFocusedDisplay' || true
    fi
    sleep 1
  done
  adb shell dumpsys activity activities | grep -E 'ResumedActivity|topResumedActivity' || true
  adb exec-out screencap -p > previews/timeout.png
  echo "Timed out waiting for $1" >&2
  return 1
}
tap() {
  read -r x y < <(python3 - "$1" "${2:-0.5}" <<'PY'
import sys, re, xml.etree.ElementTree as xml
target = sys.argv[1]
nodes = list(xml.parse("view.xml").iter("node"))
def exact(node):
    return (node.get("resource-id", "").endswith("/" + target) or node.get("text") == target
            or node.get("content-desc", "").startswith(target))
def switch(node):
    # Android 10 and earlier append ON or OFF to a switch's text.
    return node.get("class") == "android.widget.Switch" and node.get("text", "").startswith(target + " ")
for node in [n for n in nodes if exact(n)] + [n for n in nodes if switch(n)]:
    a,b,c,d = map(int, re.findall(r"\d+",node.get("bounds")))
    print(round(a+(c-a)*float(sys.argv[2])), (b+d)//2)
    break
else:
    print("Missing " + target, file=sys.stderr)
    sys.exit(1)
PY
)
  adb shell input tap "$x" "$y"
}
# Root settings includes the original tools below the two main groups.
scroll_menu() {
  sleep 1
  read -r width height < <(adb shell wm size | tail -1 | tr -d '\r' | awk -F'[: x]+' '{print $(NF-1),$NF}')
  adb shell input swipe "$((width/2))" "$((height*74/100))" "$((width/2))" "$((height/5))" 350
  wait_for_screen "$1" settings-tools
}

wait_for_screen "Customize Andronymic" setup
if [[ "$api" == 29 || "$api" == 31 || "$api" == 34 || "$api" == 35 ]]; then
  # The playback clock updates every second. A standard UI Automator dump
  # can wait indefinitely for an idle window while it is advancing.
  silk_live=1
  source scripts/test-silk.sh
  silk_live=0
fi
if grep -Fq "text=\"$version\"" view.xml; then echo "Unexpected version on home screen"; exit 1; fi
tap about
wait_for_screen "About Andronymic" about
grep -Fq "text=\"$version\"" view.xml
grep -Fq "text=\"$code\"" view.xml
tap about_back
wait_for_screen "Customize Andronymic"
tap customize
wait_for_screen "settings_search" customize
if grep -Fq 'android.widget.SeekBar' view.xml; then echo "Unexpected slider in menu"; exit 1; fi
tap "Notifications"
wait_for_screen "Regular alerts stay compact"
tap "Notification mode · Smart ›"
wait_for_screen 'text="All"' notification-sheet
tap All
wait_for_screen "Show a card for every eligible alert"
tap "Notification mode · All ›"
wait_for_screen 'text="Smart"'
tap Smart
wait_for_screen "Regular alerts stay compact"
adb shell input keyevent KEYCODE_BACK
wait_for_screen "settings_search"
tap "Notifications"
wait_for_screen "Regular alerts stay compact" smart
tap "Notification mode · Smart ›"
wait_for_screen 'text="All"'
tap All
wait_for_screen "Show a card for every eligible alert"
adb shell input keyevent KEYCODE_BACK
wait_for_screen "settings_search"
# Search finds a setting on another page and opens that page at it.
tap settings_search
adb shell input text vinyl
wait_for_screen "Vinyl artwork · Music player" search
tap "Vinyl artwork · Music player"
wait_for_screen "Lyrics from a folder" search-result
# Android 14 exercises the full onboarding flow. Other images run the same signed APK
# with the two special grants preconfigured on this fresh emulator.
if [[ "$api" != 34 ]]; then
  adb shell am wait-for-broadcast-idle >/dev/null 2>&1 || true
  adb shell settings put secure enabled_accessibility_services dev.island.astra/dev.island.IslandService
  adb shell settings put secure accessibility_enabled 1
  adb shell settings get secure enabled_accessibility_services | grep -F dev.island.astra/dev.island.IslandService
  adb shell cmd notification allow_listener dev.island.astra/dev.island.events.IslandListener
fi
adb shell am start -W --activity-clear-top -n dev.island.astra/dev.island.MainActivity
wait_for_screen "Customize Andronymic"
return_to_andronymic() {
  adb shell input keyevent KEYCODE_BACK
  sleep 1
  if ! adb shell dumpsys activity activities | grep -E 'ResumedActivity|topResumedActivity' | grep -q dev.island.astra; then
    # Some Settings variants leave an extra screen on the task stack.
    adb shell am start -W --activity-clear-top -n dev.island.astra/dev.island.MainActivity
  fi
}
tap enabled
if [[ "$api" == 34 ]]; then
  wait_for_screen "Enable Accessibility" accessibility
  grep -Fq "STEP 2 OF 3" view.xml
  tap next_access
  sleep 2
  adb shell dumpsys activity activities | grep -E 'ResumedActivity|topResumedActivity' | grep 'com.android.settings'
  adb shell settings put secure enabled_accessibility_services dev.island.astra/dev.island.IslandService
  adb shell settings put secure accessibility_enabled 1
  return_to_andronymic
  wait_for_screen "Allow notification access" notifications
  grep -Fq "STEP 3 OF 3" view.xml
  tap next_access
  sleep 2
  adb shell dumpsys activity activities | grep -E 'ResumedActivity|topResumedActivity' | grep 'com.android.settings'
  adb shell cmd notification allow_listener dev.island.astra/dev.island.events.IslandListener
  return_to_andronymic
fi
wait_for_screen "Try sample activities" ready
if grep -Fq "STEP " view.xml; then echo "Setup guide failed to collapse"; exit 1; fi
adb shell pm list instrumentation
fixture_component=$(adb shell pm list instrumentation | sed -n 's/^instrumentation:\([^ ]*IslandSmoke\) .*/\1/p' | head -1)
test -n "$fixture_component"
adb shell am instrument -w -e virtualSensors true -e recoveryCycles 10 "$fixture_component" | tee smoke.txt
grep -q 'PASS.*Virtual mic and camera passed' smoke.txt || {
  adb exec-out screencap -p > previews/instrumentation-failure.png
  adb logcat -d -b crash | tail -60
  adb logcat -d -s Island AndroidRuntime | tail -70
  adb shell dumpsys accessibility | grep -i island | head -20 || true
  adb shell dumpsys window | grep -iE 'keyguard|showing' | head -12 || true
  adb shell dumpsys notification | grep -iE 'dev.island.fixture|IslandListener' | head -20 || true
  adb logcat -d -s NotificationService | grep -iE 'fixture|shedding|rate|island' | tail -20 || true
  adb shell dumpsys activity service dev.island.astra/dev.island.events.IslandListener | tail -60 || true
  exit 1
}

# New instrumentation process per run on the same AVD. Never retry a failure.
if [[ "$api" == 31 ]]; then
  for run in {1..10}; do
    adb shell am instrument -w -e virtualSensors true -e recoveryOnly true -e recoveryCycles 10 "$fixture_component" |
      tee "previews/recovery-$run.txt"
    grep -q 'PASS.*10 wake cycles' "previews/recovery-$run.txt" || {
      adb exec-out screencap -p > previews/recovery-failure.png
      adb shell dumpsys activity service dev.island.astra/dev.island.events.IslandListener | tail -60
      exit 1
    }
  done
fi

# The built-in stopwatch starts, shows in the island and resets with no extra permission.
adb shell am start -W --activity-clear-top -n dev.island.astra/dev.island.MainActivity
wait_for_screen "Customize Andronymic"
tap customize
wait_for_screen "Live activities"
tap "Live activities"
wait_for_screen "Start stopwatch" live-activities
tap "Start stopwatch"
wait_for_screen "Pause stopwatch" stopwatch
tap "Reset stopwatch"
wait_for_screen "Start stopwatch"

# System events and the unlock motif, driven by Android's own broadcasts. Screenshots are kept
# for review; a crash in Andronymic fails the run.
adb logcat -c -b crash || true
adb shell cmd notification set_dnd on || true
sleep 1
adb exec-out screencap -p > previews/event-dnd.png
adb shell cmd notification set_dnd off || true
sleep 3
adb shell dumpsys battery unplug || true
adb shell dumpsys battery set level 4 || true
sleep 1
adb exec-out screencap -p > previews/event-battery-critical.png
adb shell dumpsys battery reset || true
if [[ "$api" == 34 || "$api" == 31 ]]; then
  # Opt into the anonymous padlock using the actual setting. Request the
  # stock swipe keyguard on this empty AVD. Never set a PIN or read a secret.
  adb shell am start -W --activity-clear-top -n dev.island.astra/dev.island.MainActivity
  wait_for_screen "Customize Andronymic"
  tap customize
  wait_for_screen "settings_search"
  tap settings_search
  adb shell input text lock
  wait_for_screen "Show pill on lock screen · Privacy"
  tap "Show pill on lock screen · Privacy"
  wait_for_screen "Show pill on lock screen"
  tap "Show pill on lock screen"
  wait_for_screen "Padlock on the lock screen" lock-settings
  adb shell locksettings set-disabled false
fi
sleep 3
adb shell input keyevent KEYCODE_SLEEP
sleep 2
adb shell input keyevent KEYCODE_WAKEUP
sleep 1
adb exec-out screencap -p > previews/lock-screen.png
adb shell dumpsys window policy | grep -iE 'keyguard|showing|occluded' > previews/keyguard.txt || true
adb shell wm dismiss-keyguard || adb shell input keyevent 82
sleep 0.4
adb exec-out screencap -p > previews/unlock-motif.png
if [[ "$api" == 31 || "$api" == 34 ]]; then
  for cycle in 1 2 3; do
    adb shell 'input keyevent KEYCODE_SLEEP; input keyevent KEYCODE_WAKEUP'
    sleep 0.5
    adb shell wm dismiss-keyguard || adb shell input keyevent 82
    sleep 0.5
    adb shell dumpsys activity service dev.island.astra/dev.island.IslandService |
      tee "previews/transition-$cycle.txt" | grep -E 'first draw|lock selected|confirmed|wake signal|screen on|user present' || true
  done
  adb shell locksettings set-disabled true
fi
sleep 2
adb shell wm dismiss-keyguard || true
if [[ "$api" == 31 || "$api" == 34 ]]; then
  adb shell dumpsys activity service dev.island.astra/dev.island.IslandService > previews/transition-final.txt
  grep -E 'first draw|lock selected|confirmed|wake signal|screen on|user present' previews/transition-final.txt || true
fi
if adb logcat -d -b crash | grep -q dev.island.astra; then
  adb logcat -d -b crash | tail -60
  echo "Andronymic crashed during system events or unlock"
  exit 1
fi
adb shell pidof dev.island.astra

# The Advanced build installs beside Standard under its own package. It must open with every
# optional feature off and request nothing on launch.
advanced="Andronymic-Advanced-$version.apk"
if [[ -f "$advanced" ]]; then
  adb install "$advanced"
  adb shell am start -W -n dev.island.astra.advanced/dev.island.MainActivity
  sleep 2
  adb exec-out screencap -p > previews/advanced-launch.png
  if adb logcat -d -b crash | grep -q dev.island.astra.advanced; then
    adb logcat -d -b crash | tail -60
    echo "The Advanced build crashed on launch"
    exit 1
  fi
  if adb shell dumpsys package dev.island.astra.advanced | grep -E '(READ_PHONE_STATE|BLUETOOTH_CONNECT|READ_CONTACTS|READ_CALL_LOG): granted=true'; then
    echo "The Advanced build holds an optional permission nobody granted"
    exit 1
  fi
  if [[ "$api" == 35 ]]; then
    wait_for_screen "Customize Andronymic"
    tap customize
    scroll_menu "Advanced"
    tap Advanced
    wait_for_screen "Optional permissions" advanced-options
    adb shell am start -W --activity-clear-top -n dev.island.astra.advanced/dev.island.MainActivity
  fi
  # Only this disposable emulator is modified. Check process restart after each revocation.
  pkg=dev.island.astra.advanced
  grants=(READ_PHONE_STATE READ_CONTACTS READ_CALL_LOG ACCESS_COARSE_LOCATION)
  if ((api >= 31)); then grants+=(BLUETOOTH_CONNECT); fi
  for permission in "${grants[@]}"; do
    for operation in grant revoke grant revoke; do
      adb shell pm "$operation" "$pkg" "android.permission.$permission"
      expected=false
      if [[ "$operation" == grant ]]; then expected=true; fi
      adb shell dumpsys package "$pkg" > advanced-permissions.txt
      grep -F "android.permission.$permission: granted=$expected" advanced-permissions.txt
      adb shell am start -W -n "$pkg/dev.island.MainActivity" > advanced-start.txt
      grep -F 'Status: ok' advanced-start.txt
    done
  done
  adb logcat -d -b crash > advanced-crash.txt
  if grep -Fq "$pkg" advanced-crash.txt; then exit 1; fi
  adb uninstall dev.island.astra.advanced
fi

# Exercise the real width controls on a synthetic song. The emulator contains no user content.
adb shell am start -W --activity-clear-top -n dev.island.astra/dev.island.MainActivity
wait_for_screen "Customize Andronymic"
tap customize
wait_for_screen "settings_search"
scroll_menu "Size and position"
tap "Size and position"
wait_for_screen "Activity cards" sizing
tap "Activity cards"
wait_for_screen "Custom card sizes" cards
if grep -Fq 'android.widget.SeekBar' view.xml; then echo "Card sliders should start hidden"; exit 1; fi
tap "Custom card sizes"
wait_for_screen "Expanded cards width" cards-expanded
tap "Custom card sizes"
adb shell input keyevent KEYCODE_BACK
wait_for_screen "Pill and position"
tap "Pill and position"
wait_for_screen "Idle pill width" pill
grep -Fq "Reset Idle pill width to Auto" view.xml
grep -Eq 'Auto · [0-9]+%' view.xml
tap "Idle pill width" 0.70
wait_for_screen "Idle pill width" idle-adjusted
tap "Reset Idle pill width to Auto"
adb shell input keyevent KEYCODE_BACK
wait_for_screen "Music player"
tap "Music player"
wait_for_screen "Preview music" player
tap "Preview music"
wait_for_screen "Stop preview" music
tap "Music and video width" 0.03
sleep 1
adb exec-out screencap -p > previews/narrow.png
tap "Music and video width" 0.75
sleep 1
adb exec-out screencap -p > previews/wide.png
tap "Reset Music and video width to"
sleep 1
adb exec-out screencap -p > previews/reset.png
if [[ "$api" == 34 ]]; then
  adb shell screenrecord --time-limit 4 --size 480x1040 --bit-rate 2000000 /sdcard/music.mp4
  adb pull /sdcard/music.mp4 previews/music.mp4
  test -s previews/music.mp4
fi
java scripts/CheckCapture.java
tap "Expanded player width" 0.05
read -r x y < player-target.txt
adb shell input swipe "$x" "$y" "$x" "$y" 660
sleep 2
adb exec-out screencap -p > previews/player.png
test -s previews/player.png

# Performance on this emulator, recorded for review and never used to pass or fail the run.
# Emulators draw in software on shared CI machines, so these figures compare work done
# (frames drawn while moving and while still) rather than a phone's real frame times.
perf="previews/performance-api$api.txt"
measure() {
  adb shell dumpsys gfxinfo dev.island.astra reset > /dev/null || true
  sleep 5
  {
    echo "== $1 (5 seconds)"
    adb shell dumpsys gfxinfo dev.island.astra | grep -E 'Total frames rendered|Janky frames|percentile' || true
  } >> "$perf"
}
measure "Expanded player, music preview playing"
if wait_for_screen "Stop preview" && tap "Stop preview"; then
  sleep 4
  measure "Nothing playing, island still"
else
  echo "== The preview could not be stopped from this screen, so no still measurement" >> "$perf"
fi
{
  echo "== Memory"
  adb shell dumpsys meminfo dev.island.astra | grep -E 'TOTAL PSS|TOTAL:|Native Heap|Java Heap|Graphics' || true
} >> "$perf"
cat "$perf"

# Inspect synthetic content only, through the same controls available on the phone.
if [[ "$api" == 34 ]]; then
  adb shell am start -W --activity-clear-top -n dev.island.astra/dev.island.MainActivity
  wait_for_screen "Try sample activities"
  tap sample
  wait_for_screen "Browse simulated activities" catalogue
  for pair in "Payments and wallet|Payment processing" "Payments and wallet|Payment complete" "Lock and unlock|Face unlock (Shizuku)" "Music and spoken audio|Audiobook" "Timers and simultaneous activities|Timer"; do
    group=${pair%|*}
    choice=${pair#*|}
    tap "Browse simulated activities"
    wait_for_screen "$group"
    tap "$group"
    wait_for_screen "$choice"
    tap "$choice"
    wait_for_screen "Previewing $choice" "sample-${choice// /-}"
    tap "Stop preview"
    wait_for_screen "Browse simulated activities"
  done
fi

# Unlocked, local-only panels. Exercise entry and return without granting more permissions.
adb shell am start -W --activity-clear-top -n dev.island.astra/dev.island.MainActivity
wait_for_screen "Customize Andronymic"
tap customize
scroll_menu "Activity panels"
tap "Activity panels"
wait_for_screen "Notification center"
tap "Notification center"
wait_for_screen "Search active notifications"
adb shell input keyevent KEYCODE_BACK
wait_for_screen "Quick controls"
tap "Quick controls"
wait_for_screen "Edit controls"
adb shell input keyevent KEYCODE_BACK
wait_for_screen "Media sessions"
tap "Media sessions"
wait_for_screen "Refresh sessions"
if adb logcat -d -b crash | grep -q 'dev.island.astra'; then exit 1; fi
echo "Private panels passed on API $api"
