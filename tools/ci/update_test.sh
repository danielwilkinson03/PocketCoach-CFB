#!/usr/bin/env bash
# Proves on a real (emulated) Android phone that a new build installs over the old one and keeps every career.
# usage: update_test.sh <old.apk> <new.apk> <folder with old saves> <folder for screenshots>
# 1. installs the old APK and gives it three careers (offseason, bowl week, middle of a game), and opens one in it
# 2. installs the new APK over it, the way a phone does (same app id, same key, higher version code or it is refused)
# 3. checks the files are untouched, then opens every career in the new build and checks nothing crashed
set -euo pipefail
OLD=$1; NEW=$2; SAVES=$3; SHOTS=$4
PKG=com.pocketcoach.cfb.debug
DIR=/data/data/$PKG/files
mkdir -p "$SHOTS"
fail() { echo "::error::Update test: $*"; adb exec-out screencap -p > "$SHOTS/failed.png" || true; adb logcat -d -t 300 | tail -80; exit 1; }
shot() { adb exec-out screencap -p > "$SHOTS/$1.png"; }
code() { adb shell dumpsys package $PKG | grep -m1 -o 'versionCode=[0-9]*' | cut -d= -f2; }
name() { adb shell dumpsys package $PKG | grep -m1 -o 'versionName=.*' | cut -d= -f2 | tr -d '\r'; }
sums() { adb shell "cd $DIR && sha256sum career_slot*.json" | tr -d '\r'; }
crashed() { adb logcat -d -b crash | grep -q "$PKG"; }
start() { adb shell am force-stop $PKG; adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null; sleep 12; }
# Finds text on the screen and taps it, scrolling down a little if it is not visible yet.
tap() {
  for _ in 1 2 3 4 5 6; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
    at=$(adb shell cat /sdcard/ui.xml 2>/dev/null | python3 -c '
import re, sys
m = re.search(r"text=\"%s[^\"]*\".*?bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"" % re.escape(sys.argv[1]), sys.stdin.read())
if m:
    a, b, c, d = map(int, m.groups())
    print((a + c) // 2, (b + d) // 2)' "$1") || true
    if [ -n "$at" ]; then adb shell input tap $at; return 0; fi
    adb shell input swipe 500 1500 500 900 400; sleep 2
  done
  return 1
}
# Opens the career in a slot from the title screen. The app writes the slot number to last_slot only once it has loaded.
open_slot() {
  adb shell "echo 5 > $DIR/last_slot"
  start
  tap "Slot $1 " || fail "slot $1 is not on the title screen of $2"
  for _ in $(seq 1 60); do
    if crashed; then fail "$2 crashed opening slot $1"; fi
    if [ "$(adb shell cat $DIR/last_slot | tr -d '\r')" = "$1" ]; then sleep 5; shot "$2-slot$1"; echo "$2 opened slot $1"; return 0; fi
    sleep 2
  done
  fail "$2 did not open slot $1"
}

adb wait-for-device; adb root; sleep 3; adb wait-for-device
adb logcat -b crash -c || true
adb install "$OLD"
OLD_CODE=$(code); echo "Old build: $(name) ($OLD_CODE)"
start
OWNER=$(adb shell stat -c %u:%g $DIR | tr -d '\r')
slot=0
for f in v48-offseason-hc v48-bowl-week-oc v48-mid-game; do
  slot=$((slot + 1))
  adb push "$SAVES/$f.json" /data/local/tmp/save.json >/dev/null
  adb shell "cp /data/local/tmp/save.json $DIR/career_slot$slot.json && printf 'Update test $slot\n$f\n' > $DIR/career_slot$slot.meta && echo 1 > $DIR/last_slot && chown $OWNER $DIR/* && restorecon -R $DIR"
done
open_slot 1 old
adb shell input keyevent KEYCODE_HOME; sleep 6
adb shell am force-stop $PKG
BEFORE=$(sums); echo "$BEFORE"

# The update. Android refuses it if the app id, key or version code is wrong.
adb install -r "$NEW" || fail "the phone refused the new build as an update"
NEW_CODE=$(code); echo "New build: $(name) ($NEW_CODE)"
[ "$NEW_CODE" -gt "$OLD_CODE" ] || fail "version code $NEW_CODE is not above $OLD_CODE"
[ "$(sums)" = "$BEFORE" ] || fail "the update changed or lost a save"
start; shot new-title
for s in 1 2 3; do
  open_slot $s new
  adb shell input keyevent KEYCODE_HOME; sleep 6
  adb shell "test -s $DIR/career_slot$s.json" || fail "slot $s is gone after opening it"
done
if crashed; then fail "the new build crashed"; fi
echo "PASS: version $OLD_CODE updated to $NEW_CODE in place and all three careers opened."
