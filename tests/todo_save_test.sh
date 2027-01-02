#!/usr/bin/env bash
# The to-do app keeps its list from one start to the next, also when Android ends it right after
# a change, and it never writes over a file that it can't read.
# Install the app first. Needs ANDROID_HOME and a running emulator.
set -uo pipefail
adb="$ANDROID_HOME/platform-tools/adb"
app=org.attoxp.android.app
out="${AXP_OUT:-.build/android/todo-save}"
mkdir -p "$out"

stop() { "$adb" shell am force-stop "$app"; }
launch() { "$adb" shell am start -W -n "$app/org.attoxp.android.MainActivity" "$@" >/dev/null; }
smoke() { # the number of a script in the app's smoke.c
  stop
  "$adb" logcat -c
  launch --ez axp_smoke true --ei axp_smoke_start "$1"
  local line=""
  for _ in $(seq 1 300); do
    line="$("$adb" logcat -d -s AttoXP:* | grep -m1 AXP_SMOKE)" && break
    sleep 0.2
  done
  echo "  start $1: ${line#*: }"
  case "$line" in *"AXP_SMOKE PASS"*) ;; *) return 1 ;; esac
}
file_is() {
  "$adb" exec-out run-as "$app" cat files/todos.txt > "$out/todos.txt"
  printf "$1" | cmp - "$out/todos.txt" || { echo "  todos.txt is wrong:" >&2; cat "$out/todos.txt" >&2; return 1; }
}
saved_soon() { # a line of the file
  for _ in $(seq 1 20); do
    "$adb" exec-out run-as "$app" cat files/todos.txt 2>/dev/null | grep -q "$1" && return 0
    sleep 0.1
  done
  echo "  not saved: $1" >&2
  return 1
}
see() { # a text on screen, whose middle goes into $at
  for _ in $(seq 1 10); do
    "$adb" shell uiautomator dump /sdcard/axp.xml >/dev/null 2>&1
    at="$("$adb" exec-out cat /sdcard/axp.xml | sed 's/<node/\n<node/g' | grep -m1 "$1" |
      sed -nE 's/.* bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/p' |
      awk '{ print int(($1 + $3) / 2), int(($2 + $4) / 2) }')"
    [ -n "$at" ] && return 0
    sleep 1
  done
  echo "  no $1 on screen" >&2
  return 1
}
tap() { see "$1" && "$adb" shell input tap $at; }

four_starts() {
  smoke 1 && smoke 2 && smoke 3 && file_is 'to-dos 1\n1\tMilk 牛\n0\tEggs\n'
}
ended_by_android() {
  stop; launch
  see 'text="Eggs"' && tap android.widget.EditText && sleep 1 && "$adb" shell input text Tea && tap 'text="Add"' &&
    saved_soon Tea || return 1
  stop; launch
  see 'text="Tea"' && file_is 'to-dos 1\n1\tMilk 牛\n0\tEggs\n0\tTea\n'
}
unreadable() {
  stop
  "$adb" shell "run-as $app sh -c 'echo not a list > files/todos.txt'"
  smoke 4 && file_is 'not a list\n'
}

failed=0
"$adb" shell pm clear "$app" >/dev/null
for step in four_starts ended_by_android unreadable; do
  echo "$step"
  if "$step"; then echo "  ok"; else
    failed=1
    echo "TODO_SAVE_TEST FAIL: $step" >&2
    "$adb" exec-out screencap -p > "$out/$step.png"
    "$adb" logcat -d -s AttoXP:* AndroidRuntime:E DEBUG:* | tail -20
    break
  fi
done
[ "$failed" = 0 ] && echo "TODO_SAVE_TEST PASS"
exit "$failed"
