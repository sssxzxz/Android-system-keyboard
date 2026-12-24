#!/usr/bin/env bash
# Run on a dedicated emulator only: tests reset the keyboard's settings.
# Build first: ./gradlew assembleRelease assembleReleaseAndroidTest -PtestBuildType=release
set -uo pipefail
OUT=device-test; mkdir -p "$OUT"
PKG=com.sssxzxz.productkeyboard
NEW=app/build/outputs/apk/release/app-release.apk
TEST=app/build/outputs/apk/androidTest/release/app-release-androidTest.apk
BASE=/tmp/baseline/app/build/outputs/apk/debug/app-debug.apk
RUN="am instrument -w -r"
RUNNER=$PKG.test/android.test.InstrumentationTestRunner

use() {
  adb uninstall $PKG.test >/dev/null 2>&1; adb uninstall $PKG >/dev/null 2>&1
  adb install -r "$1" && adb install -r -t "$TEST" || exit 1
  adb shell ime enable $PKG/.ProductIme; adb shell ime set $PKG/.ProductIme
  sleep 3
}
adb shell input keyevent 82; adb shell settings put system screen_off_timeout 1800000
# Emulator system dialogs would cover the keyboard.
adb shell settings put global hide_error_dialogs 1
sleep 20

if [ -f "$BASE" ]; then
  use "$BASE"
  for i in 1 2 3; do adb shell $RUN -e class $PKG.TypingSmoothnessTest $RUNNER; done > "$OUT/baseline.txt" 2>&1
fi
use "$NEW"
for i in 1 2 3; do adb shell $RUN -e class $PKG.TypingSmoothnessTest $RUNNER; done > "$OUT/current.txt" 2>&1
adb logcat -c
adb shell $RUN $RUNNER > "$OUT/tests.txt" 2>&1
adb logcat -d -t 3000 > "$OUT/logcat.txt"
adb shell screencap -p /sdcard/s.png && adb pull /sdcard/s.png "$OUT/" >/dev/null

echo "== 0.2.0 =="; grep 'bench=' "$OUT/baseline.txt"
echo "== current =="; grep 'bench=' "$OUT/current.txt"
echo "== all tests =="; grep -vE 'INSTRUMENTATION_STATUS(_CODE)?: ?(id|numtests|current|1|0|class|test)' "$OUT/tests.txt" | tail -60
grep -qE '^OK \([0-9]+ tests\)' "$OUT/tests.txt"
