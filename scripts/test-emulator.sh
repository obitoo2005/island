#!/usr/bin/env bash
set -euo pipefail
# Use only the disposable, wiped AVD created for this job.
test "${GITHUB_ACTIONS:-}" = true
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
export ANDROID_USER_HOME="$HOME/.android"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
mkdir -p "$ANDROID_AVD_HOME"
image="system-images;android-34;default;x86_64"
if [[ ! -d "$ANDROID_HOME/system-images/android-34/default/x86_64" ]]; then
  sdkmanager emulator platform-tools "$image" >/dev/null
fi
echo no | avdmanager create avd -n astra_check -k "$image" -d pixel_5 --force -p "$ANDROID_AVD_HOME/astra_check.avd"
if [[ ! -f "$ANDROID_AVD_HOME/astra_check.ini" ]]; then
  test -s "$ANDROID_AVD_HOME/astra_check.avd/config.ini"
  printf 'avd.ini.encoding=UTF-8\npath=%s\ntarget=android-34\n' "$ANDROID_AVD_HOME/astra_check.avd" >"$ANDROID_AVD_HOME/astra_check.ini"
fi
emulator -list-avds
sudo chgrp "$(id -gn)" /dev/kvm
sudo chmod g+rw /dev/kvm
export ANDROID_SERIAL=emulator-5554
emulator -avd astra_check -port 5554 -no-snapshot -no-window -no-audio -camera-back emulated -no-boot-anim -gpu swiftshader -wipe-data -accel on > avd.log 2>&1 &
pid=$!
trap 'adb emu kill >/dev/null 2>&1 || true' EXIT
for pass in {1..120}; do
  if ! kill -0 "$pid" 2>/dev/null; then tail -60 avd.log; exit 1; fi
  if [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" = 1 ]]; then break; fi
  sleep 2
done
test "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1
adb shell input keyevent 82
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell wm dismiss-keyguard
adb shell svc power stayon true
adb install Island-Astra-6.3.1.apk
fixture=$(find smoke/build/outputs/apk -name '*.apk' -print -quit)
adb install -g "$fixture"
adb shell am start -W -n dev.island.astra/dev.island.MainActivity
mkdir -p previews
wait_for_screen() {
  for attempt in {1..5}; do
    adb shell rm -f /sdcard/window.xml
    if adb shell uiautomator dump /sdcard/window.xml >/dev/null &&
        adb exec-out cat /sdcard/window.xml > view.xml &&
        grep -Fq "$1" view.xml; then
      # Wait for the compositor to present the newly verified view.
      sleep 1
      if [[ -n "${2:-}" ]]; then adb exec-out screencap -p > "previews/$2.png"; fi
      return 0
    fi
    sleep 1
  done
  adb shell dumpsys activity activities | grep -E 'ResumedActivity|topResumedActivity' || true
  adb exec-out screencap -p > previews/timeout.png
  echo "Timed out waiting for $1" >&2
  return 1
}
tap() {
  read -r x y < <(python3 - "$1" <<'PY'
import sys, re, xml.etree.ElementTree as xml
for node in xml.parse("view.xml").iter("node"):
    if node.get("resource-id", "").endswith("/" + sys.argv[1]) or node.get("text") == sys.argv[1]:
        a,b,c,d = map(int, re.findall(r"\d+",node.get("bounds")))
        print((a+c)//2,(b+d)//2)
        break
else:
    print("Missing " + sys.argv[1], file=sys.stderr)
    sys.exit(1)
PY
)
  adb shell input tap "$x" "$y"
}
wait_for_screen "Customize Astra" setup
tap customize
wait_for_screen "Smart" customize
tap Smart
wait_for_screen "Regular alerts stay compact"
adb shell input keyevent KEYCODE_BACK
wait_for_screen "Customize Astra"
tap customize
wait_for_screen "Regular alerts stay compact" smart
tap All
wait_for_screen "Show a card for every eligible alert"
adb shell input keyevent KEYCODE_BACK
wait_for_screen "Customize Astra"
return_to_astra() {
  adb shell input keyevent KEYCODE_BACK
  sleep 1
  if ! adb shell dumpsys activity activities | grep -E 'ResumedActivity|topResumedActivity' | grep -q dev.island.astra; then
    # Some Settings variants leave an extra screen on the task stack.
    adb shell am start -W --activity-clear-top -n dev.island.astra/dev.island.MainActivity
  fi
}
tap enabled
wait_for_screen "Enable Accessibility" accessibility
grep -Fq "STEP 2 OF 3" view.xml
tap next_access
sleep 2
adb shell dumpsys activity activities | grep -E 'ResumedActivity|topResumedActivity' | grep 'com.android.settings'
adb shell settings put secure enabled_accessibility_services dev.island.astra/dev.island.IslandService
adb shell settings put secure accessibility_enabled 1
return_to_astra
wait_for_screen "Allow notification access" notifications
grep -Fq "STEP 3 OF 3" view.xml
tap next_access
sleep 2
adb shell dumpsys activity activities | grep -E 'ResumedActivity|topResumedActivity' | grep 'com.android.settings'
adb shell cmd notification allow_listener dev.island.astra/dev.island.events.IslandListener
return_to_astra
wait_for_screen "Try sample activities" ready
if grep -Fq "STEP " view.xml; then echo "Setup guide failed to collapse"; exit 1; fi
adb shell pm list instrumentation
fixture_component=$(adb shell pm list instrumentation | sed -n 's/^instrumentation:\([^ ]*IslandSmoke\) .*/\1/p' | head -1)
test -n "$fixture_component"
adb shell am instrument -w -e virtualSensors true "$fixture_component" | tee smoke.txt
grep -q 'PASS.*Virtual mic and camera passed' smoke.txt || {
  adb logcat -d -b crash | tail -60
  adb logcat -d -s Island AndroidRuntime | tail -70
  adb shell dumpsys accessibility | grep -i island | head -20 || true
  exit 1
}
