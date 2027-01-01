#!/usr/bin/env bash
# Types "hel" on the emulator's own keyboard, presses the button in tests/press_app and
# types one more "l". The press ends the unfinished word. A keyboard that isn't told
# sends the whole word again, and the field shows "helhell".
# Start the app first. Needs ANDROID_HOME and a running emulator.
set -euo pipefail
adb="$ANDROID_HOME/platform-tools/adb"
out="${AXP_OUT:-.build/android/press}"
mkdir -p "$out"
trap '"$adb" exec-out screencap -p > "$out/smoke.png" || true' EXIT

dump() { # one line per view; pass --windows to include the keyboard
  "$adb" shell rm -f /sdcard/axp.xml
  "$adb" shell uiautomator dump "$@" /sdcard/axp.xml >/dev/null 2>&1 || true
  "$adb" exec-out cat /sdcard/axp.xml | sed 's/<node/\n<node/g' > "$out/views.xml"
}
center() { # of the first view that matches, or nothing
  { grep -E "$1" "$out/views.xml" || true; } |
    sed -nE 's/.* bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/p' |
    awk 'NR == 1 { print int(($1 + $3) / 2), int(($2 + $4) / 2) }'
}
find_view() { # waits for it, then prints where it is
  local at
  for _ in $(seq 1 15); do
    dump "${@:2}"
    at="$(center "$1")"
    if [ -n "$at" ]; then echo "$at"; return; fi
    sleep 1
  done
  echo "REAL_KEYBOARD_TEST FAIL: nothing on screen matches $1" >&2
  return 1
}
expect() {
  for _ in $(seq 1 10); do
    dump
    if grep -q "text=\"$1\"" "$out/views.xml" && grep -q "text=\"$2\"" "$out/views.xml"; then
      echo "saw \"$1\" and \"$2\""
      return
    fi
    sleep 1
  done
  echo "REAL_KEYBOARD_TEST FAIL: wanted \"$1\" and \"$2\", got:" >&2
  grep -oE ' text="[^"]+"' "$out/views.xml" >&2 || true
  return 1
}

"$adb" shell settings put secure show_ime_with_hard_keyboard 1
field="$(find_view 'class="android.widget.EditText"')"
button="$(find_view 'text="Count"')"
"$adb" shell input tap $field
l="$(find_view 'content-desc="l"' --windows)" # the keyboard is up
h="$(center 'content-desc="h"')"
e="$(center 'content-desc="e"')"
for key in "$h" "$e" "$l"; do
  "$adb" shell input tap $key
  sleep 1
done
expect hel 'Hi hel!'
"$adb" shell input tap $button
expect hel 'pressed=1'
"$adb" shell input tap $l
expect hell 'Hi hell!'
echo "REAL_KEYBOARD_TEST PASS"
