#!/usr/bin/env bash
set -euo pipefail
# Use only the disposable, wiped AVD created for this job.
test "${GITHUB_ACTIONS:-}" = true
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/emulator:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
image="system-images;android-34;default;x86_64"
sdkmanager emulator platform-tools "$image" >/dev/null
echo no | avdmanager create avd -n astra_check -k "$image" -d pixel_5 --force
sudo chgrp "$(id -gn)" /dev/kvm
sudo chmod g+rw /dev/kvm
export ANDROID_SERIAL=emulator-5554
emulator -avd astra_check -port 5554 -no-snapshot -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -wipe-data -accel on > avd.log 2>&1 &
pid=$!
trap 'adb emu kill >/dev/null 2>&1 || true' EXIT
for pass in {1..120}; do
  if ! kill -0 "$pid" 2>/dev/null; then tail -60 avd.log; exit 1; fi
  if [[ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)" = 1 ]]; then break; fi
  sleep 2
done
test "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1
adb shell input keyevent 82
adb shell svc power stayon true
adb install -g Island-Astra-6.3.apk
adb install -g smoke/build/outputs/apk/debug/smoke-debug.apk
adb shell am start -W -n dev.island.astra/dev.island.MainActivity
mkdir -p previews
capture() {
  sleep 1
  adb exec-out screencap -p > "previews/$1.png"
  adb shell uiautomator dump /sdcard/window.xml >/dev/null
  adb exec-out cat /sdcard/window.xml > view.xml
}
tap() {
  read -r x y < <(python3 - "$1" <<'PY'
import sys, re, xml.etree.ElementTree as xml
for node in xml.parse("view.xml").iter("node"):
    if node.get("resource-id", "").endswith("/" + sys.argv[1]):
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
capture home
tap customize
capture customize
grep -q "Smart" view.xml
adb shell input keyevent KEYCODE_BACK
capture setup
tap enabled
sleep 1
adb shell cmd notification allow_listener dev.island.astra/dev.island.events.IslandListener
adb shell settings put secure enabled_accessibility_services dev.island.astra/dev.island.IslandService
adb shell settings put secure accessibility_enabled 1
sleep 5
adb shell pm list instrumentation
adb shell am instrument -w dev.island.fixture/dev.island.fixture.IslandSmoke | tee smoke.txt
grep -q 'PASS' smoke.txt || { adb logcat -d -b crash | tail -60; exit 1; }
