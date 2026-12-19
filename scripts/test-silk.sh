# Sourced only inside test-emulator.sh on a fresh, empty AVD.
# Exercise the actual signed app via accessibility, without exported test endpoints.
# Regression guard for measuring the artwork after the first layout pass.
python3 - <<'CHECK'
import re, xml.etree.ElementTree as ET
nodes = list(ET.parse('view.xml').iter('node'))
def bounds(node):
    return [int(x) for x in re.findall(r'-?\d+', node.get('bounds'))]
right = max(bounds(n)[2] for n in nodes)
head = next(n for n in nodes if n.get('content-desc') == 'Expand Music preview')
x1, y1, x2, y2 = bounds(head)
assert 0 < x1 < x2 < right and y2-y1 > .12*right, (right, bounds(head))
CHECK
if [[ "$api" == 35 ]]; then
  adb shell screenrecord --bit-rate 4800000 --size 720x1560 --time-limit 60 /sdcard/silk.mp4 >recording.log 2>&1 &
  recorder=$!
fi
tap "Expand Music preview"
wait_for_screen "Collapse Music preview" silk-expanded
tap Pause
wait_for_screen 'content-desc="Play"' paused
tap Play
wait_for_screen 'content-desc="Pause"'
tap "Collapse Music preview"
wait_for_screen "Expand Music preview"
for kind in Message Call Timer Music; do
  tap "Preview $kind"
  wait_for_screen "Expand $kind preview" "silk-$kind"
  if [[ "$kind" == Timer && "$api" == 35 ]]; then
    wait_for_screen "Restart Timer preview" silk-finished
    tap "Restart Timer preview"
    wait_for_screen "Expand Timer preview"
  fi
done
tap design_tab
wait_for_screen "Music width" design
original_width=$(grep -o 'Music width, [0-9.]* dp' view.xml | head -1)
test -n "$original_width"
tap ruler 0.55
wait_for_screen "Music width" design-adjusted
if grep -Fq "$original_width" view.xml; then echo "Width did not respond to ruler"; exit 1; fi
tap Height
wait_for_screen "Pill height adjustment" design-height
tap Offset
wait_for_screen "Vertical offset" design-offset
tap "Cobalt material"
wait_for_screen "Cobalt material" design-cobalt
tap "Open lock screen preview"
wait_for_screen "Collapse Music preview" preview-cobalt
adb shell input keyevent KEYCODE_BACK
wait_for_screen "Vertical offset"
tap Reset
wait_for_screen "Vertical offset"
tap "Open lock screen preview"
wait_for_screen "Collapse Music preview" silk-lock
adb shell input keyevent KEYCODE_BACK
wait_for_screen "Vertical offset"
# Back must abandon staged changes (even reset) without writing any dimensions.
adb shell input keyevent KEYCODE_BACK
wait_for_screen "Customize Andronymic"
tap design_tab
wait_for_screen "$original_width"
if ! grep -Fq "/apply_design" view.xml; then scroll_menu "apply_design"; fi
tap apply_design
wait_for_screen "Customize Andronymic"
if [[ "$api" == 35 ]]; then
  if wait "$recorder"; then adb pull /sdcard/silk.mp4 previews/silk.mp4 || true; fi
  silk_live=0
  for item in "Replies and switcher" "Privacy" "Controls and haptics" "Profiles and transfer" "Diagnostics" "Appearance" "Preview studio"; do
    tap customize
    wait_for_screen "settings_search"
    case "$item" in
      "Profiles and transfer"|"Diagnostics"|"Appearance"|"Preview studio") scroll_menu "$item" ;;
    esac
    tap "$item"
    wait_for_screen 'text="Back"' "${item// /-}"
    adb shell input keyevent KEYCODE_BACK
    wait_for_screen "design_tab"
    adb shell input keyevent KEYCODE_BACK
    wait_for_screen "Customize Andronymic"
  done
fi
echo "Silk previews, ruler, materials and navigation passed on API $api"
