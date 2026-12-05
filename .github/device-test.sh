#!/usr/bin/env bash
# Installs the keyboard and its on-device tests on the emulator, records the screen while
# they run, then collects screenshots, the recording and the test report in device-results/.
set -u
OUT=device-results
mkdir -p "$OUT"
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
# Start from a fresh keyboard (nothing learned from earlier runs).
adb shell pm clear com.pinyinkeys.ime > /dev/null
adb shell screenrecord --bit-rate 2000000 --time-limit 170 /sdcard/run.mp4 &
REC=$!
adb shell am instrument -w -r com.pinyinkeys.ime.test/androidx.test.runner.AndroidJUnitRunner > "$OUT/report.txt" 2>&1
kill -INT $REC 2>/dev/null; sleep 3
adb pull /sdcard/run.mp4 "$OUT/screen-recording.mp4" || true
adb pull /sdcard/Android/data/com.pinyinkeys.ime/files/screenshots "$OUT/" || true
adb exec-out screencap -p > "$OUT/final-screen.png" || true
grep -E "INSTRUMENTATION_STATUS: (test|stack)=|^OK|FAILURES|Tests run" "$OUT/report.txt" | head -80
# Pass only if every test passed.
grep -q "^OK (" "$OUT/report.txt"
