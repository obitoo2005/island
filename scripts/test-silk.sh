# Sourced only inside test-emulator.sh on a fresh, empty AVD.
# Exercise the actual signed app via accessibility, without exported test endpoints.
if [[ "$api" == 35 ]]; then
  adb shell screenrecord --bit-rate 4600000 --time-limit 45 /sdcard/silk.mp4 >recording.log 2>&1 &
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
done
tap design_tab
wait_for_screen "Music width" design
tap ruler 0.55
wait_for_screen "Music width" design-adjusted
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
wait_for_screen "Music width"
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
    wait_for_screen "settings_search"
    adb shell input keyevent KEYCODE_BACK
    wait_for_screen "Customize Andronymic"
  done
fi
echo "Silk previews, ruler, materials and navigation passed on API $api"
