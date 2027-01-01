#!/usr/bin/env bash
# Starts the counter again while its old screen still exists. Android often creates the
# new screen before it destroys the old one, and the runtime runs one app at a time.
#   restart: the task is cleared, so the new screen starts over and must keep working
#            after the old one is destroyed.
#   second launch: another app opens it in a new task. The same screen must come back.
# Install the counter first. Needs ANDROID_HOME and a running emulator.
set -uo pipefail
adb="$ANDROID_HOME/platform-tools/adb"
app=org.attoxp.android.app
out="${AXP_OUT:-.build/android/restart}"
mkdir -p "$out"

launch() { "$adb" shell am start -W -n "$app/org.attoxp.android.MainActivity" "$@" >/dev/null; }
dump() { # one line per view
  "$adb" shell rm -f /sdcard/axp.xml
  "$adb" shell uiautomator dump /sdcard/axp.xml >/dev/null 2>&1
  "$adb" exec-out cat /sdcard/axp.xml 2>/dev/null | sed 's/<node/\n<node/g' > "$out/views.xml"
}
expect() { # the text on screen
  for _ in $(seq 1 8); do
    dump
    if grep -q "text=\"$1\"" "$out/views.xml"; then echo "  saw \"$1\""; return 0; fi
    sleep 1
  done
  echo "  wanted \"$1\", got: $(grep -oE ' text="[^"]+"' "$out/views.xml" | tr '\n' ' ')" >&2
  return 1
}
press_plus() { # after expect, so views.xml is fresh
  local at
  at="$(grep 'text="+"' "$out/views.xml" | head -1 |
    sed -nE 's/.* bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/p' |
    awk '{ print int(($1 + $3) / 2), int(($2 + $4) / 2) }')"
  [ -n "$at" ] || { echo "  no + button" >&2; return 1; }
  "$adb" shell input tap $at
}
lifecycle() { "$adb" logcat -d -b events | grep -E 'wm_on_(create|destroy)_called.*attoxp' | grep -oE 'wm_on_(create|destroy)_called'; }
old_screen_destroyed() {
  for _ in $(seq 1 60); do
    if lifecycle | grep -q destroy; then
      echo "  order: $(lifecycle | tr '\n' ' ')"
      # Otherwise this run did not test two screens at once.
      [ "$(lifecycle | head -1)" = wm_on_create_called ] && return 0
      echo "  the old screen was destroyed before the new one started" >&2
      return 1
    fi
    sleep 0.5
  done
  echo "  the old screen was never destroyed" >&2
  return 1
}

restart() {
  "$adb" logcat -b events -c
  launch --activity-clear-task && expect "Count: 0" && press_plus && expect "Count: 1" &&
    old_screen_destroyed && press_plus && expect "Count: 2"
}
second_launch() {
  launch -a android.intent.action.VIEW -f 0x18000000 && # NEW_TASK | MULTIPLE_TASK
    expect "Count: 1" && press_plus && expect "Count: 2"
}
fresh() { "$adb" shell am force-stop "$app"; launch && expect "Count: 0" && press_plus && expect "Count: 1"; }

failed=0
"$adb" logcat -c
run() {
  echo "$1"
  if fresh && "$2"; then echo "  ok"; else
    failed=1
    echo "RESTART_TEST FAIL: $1" >&2
    "$adb" exec-out screencap -p > "$out/$2.png"
  fi
}
run "restart, first time" restart
run "restart, second time" restart
run "second launch" second_launch
"$adb" logcat -d -s AttoXP:* AndroidRuntime:E | tail -20
[ "$failed" = 0 ] && echo "RESTART_TEST PASS"
exit "$failed"
