#!/usr/bin/env bash
# Run on a dedicated emulator only: tests reset the keyboard's settings.
# Build first: ./gradlew assembleRelease assembleReleaseAndroidTest -PtestBuildType=release
# Optional old versions for upgrade and smoothness comparison: /tmp/old/0.1.10.apk, /tmp/old/0.2.0.apk
set -uo pipefail
OUT=device-test; mkdir -p "$OUT"
PKG=com.sssxzxz.productkeyboard
NEW=app/build/outputs/apk/release/app-release.apk
TEST=app/build/outputs/apk/androidTest/release/app-release-androidTest.apk
OLD=/tmp/old
FAILED=0

run() { # log-name, extra arguments
  local log="$OUT/$1.txt"; shift
  timeout 300 adb shell am instrument -w -r "$@" $PKG.test/android.test.InstrumentationTestRunner >> "$log" 2>&1 || echo "TIMEOUT/ERROR $*" | tee -a "$log"
  grep -hE 'bench=|^OK \(|^FAILURES|^Tests run|Error|Exception|TIMEOUT|at com\.sssxzxz' "$log" | tail -25
}
passed() { grep -qE '^OK \(' "$OUT/$1.txt" && ! grep -qE '^FAILURES|TIMEOUT' "$OUT/$1.txt" || { echo "FAILED: $1"; FAILED=1; }; }
select_ime() { adb shell ime enable $PKG/.ProductIme; adb shell ime set $PKG/.ProductIme; sleep 3; }
fresh() {
  adb uninstall $PKG.test >/dev/null 2>&1; adb uninstall $PKG >/dev/null 2>&1
  adb install "$1" && adb install -t "$TEST" || exit 1
  select_ime
}
adb shell input keyevent 82; adb shell settings put system screen_off_timeout 1800000
adb shell settings put global hide_error_dialogs 1
sleep 15

for v in 0.1.10 0.2.0; do [ -f $OLD/$v.apk ] || continue
  echo "== upgrade from $v =="
  fresh $OLD/$v.apk
  run "seed-$v" -e class $PKG.UpgradeTest#testSeed; passed "seed-$v"
  adb install -r "$NEW" || { echo "FAILED: install over $v"; FAILED=1; }
  select_ime
  run "upgrade-$v" -e class $PKG.UpgradeTest#testVerify; passed "upgrade-$v"
  adb pull /sdcard/Android/data/$PKG/files "$OUT/shots-$v" >/dev/null 2>&1
  grep -q 'upgrade from versionCode' "$OUT/upgrade-$v.txt" || { echo "FAILED: $v data was not verified"; FAILED=1; }
done
if [ -f $OLD/0.2.0.apk ]; then
  echo "== smoothness 0.2.0 (failures expected) =="; fresh $OLD/0.2.0.apk
  for i in 1 2; do run "baseline-$i" -e class $PKG.TypingSmoothnessTest; done
fi
echo "== smoothness current =="; fresh "$NEW"
for i in 1 2; do run "current-$i" -e class $PKG.TypingSmoothnessTest; done
echo "== all tests =="
adb logcat -c
run all; passed all
adb logcat -d -t 4000 > "$OUT/logcat.txt"
exit $FAILED
