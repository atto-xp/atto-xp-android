#!/usr/bin/env bash
# Uses the to-do app, which is an Atto process, as a person does: with taps, the Back button and
# the Home screen. Its process must outlive the activity, and its list the process.
# Install the app first. Needs ANDROID_HOME and a running emulator.
set -uo pipefail
adb="$ANDROID_HOME/platform-tools/adb"
app=org.attoxp.android.app
out="${AXP_OUT:-.build/android/todo-process}"
mkdir -p "$out"

launch() { "$adb" shell am start -W -n "$app/org.attoxp.android.MainActivity" "$@" >/dev/null; }
dump() { # one line per view
  "$adb" shell rm -f /sdcard/axp.xml
  "$adb" shell uiautomator dump /sdcard/axp.xml >/dev/null 2>&1
  "$adb" exec-out cat /sdcard/axp.xml 2>/dev/null | sed 's/<node/\n<node/g' > "$out/views.xml"
}
expect() { # texts that are all on screen; a ! before one means that it is not
  for _ in $(seq 1 10); do
    dump
    local all=1 text
    for text in "$@"; do
      if [ "${text#!}" != "$text" ]; then ! grep -q "text=\"${text#!}\"" "$out/views.xml" || all=0
      else grep -q "text=\"$text\"" "$out/views.xml" || all=0; fi
    done
    if [ "$all" = 1 ] && grep -q 'text=' "$out/views.xml"; then echo "  saw $*"; return 0; fi
    sleep 1
  done
  echo "  wanted $*, got: $(grep -oE ' text="[^"]+"' "$out/views.xml" | tr '\n' ' ')" >&2
  return 1
}
tap() { # after expect, so views.xml is fresh
  local at
  at="$(grep "$1" "$out/views.xml" | head -1 |
    sed -nE 's/.* bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/p' |
    awk '{ print int(($1 + $3) / 2), int(($2 + $4) / 2) }')"
  [ -n "$at" ] || { echo "  no $1" >&2; return 1; }
  "$adb" shell input tap $at
}
add() { tap android.widget.EditText && sleep 1 && "$adb" shell input text "$1" && expect "$1" && tap 'text="Add"' && expect "$1" "New to-do"; }
pid() { "$adb" shell pidof "$app" | tr -d '\r'; }
same_process() { [ "$(pid)" = "$process" ] || { echo "  Android started a new process" >&2; return 1; }; }
back() { "$adb" shell input keyevent KEYCODE_BACK; }
made() { "$adb" logcat -d -b events | grep -cE "wm_on_create_called.*attoxp"; }

two_screens() {
  add Milk && tap 'text="Settings"' && expect "Remove all" "!Milk" && back && expect Milk "!Remove all" &&
    tap 'text="Settings"' && expect "Remove all" && tap 'Navigate up' && expect Milk "!Remove all"
}
new_activity() { # a change that the activity does not handle itself
  process="$(pid)"
  tap 'text="Settings"' && expect "Remove all" || return 1
  local before; before="$(made)"
  "$adb" shell cmd uimode night yes >/dev/null
  sleep 2
  [ "$(made)" -gt "$before" ] || { echo "  Android made no new activity" >&2; return 1; }
  expect "Remove all" "!Milk" && back && expect Milk && add Eggs && same_process
  local result=$?
  "$adb" shell cmd uimode night no >/dev/null
  sleep 2
  [ "$result" = 0 ] && expect Milk Eggs && same_process
}
leave_and_return() {
  process="$(pid)"
  back; sleep 1
  launch && expect Milk Eggs && same_process || return 1
  "$adb" shell input keyevent KEYCODE_HOME; sleep 1
  launch && expect Milk Eggs && same_process
}
clears() { tap 'text="Settings"' && expect "Remove all" && tap 'text="Remove all"' && back && expect "New to-do" "!Milk" "!Eggs"; }

failed=0
"$adb" shell pm clear "$app" >/dev/null
"$adb" logcat -b all -c
launch
expect "New to-do" || failed=1
for step in two_screens new_activity leave_and_return clears; do
  echo "$step"
  if "$step"; then echo "  ok"; else
    failed=1
    echo "TODO_PROCESS_TEST FAIL: $step" >&2
    "$adb" exec-out screencap -p > "$out/$step.png"
    break
  fi
done
"$adb" logcat -d -s AttoXP:* AndroidRuntime:E | tail -20
[ "$failed" = 0 ] && echo "TODO_PROCESS_TEST PASS"
exit "$failed"
