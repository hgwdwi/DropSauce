#!/usr/bin/env bash
set -Eeuo pipefail

WORKSPACE="${GITHUB_WORKSPACE:-$PWD}"
APK="$WORKSPACE/app/build/outputs/apk/github/release/app-github-release.apk"
TEMP_ROOT="${RUNNER_TEMP:-${TMPDIR:-/tmp}}"
PACKAGE="org.haziffe.dropsauce"

test -s "$APK"
adb wait-for-device
adb logcat -c
adb install -r "$APK"

LAUNCH_OUTPUT="$(adb shell am start -W \
  -a android.intent.action.MAIN \
  -c android.intent.category.LAUNCHER \
  -p "$PACKAGE" 2>&1)"
printf '%s\n' "$LAUNCH_OUTPUT"
grep -q 'Status: ok' <<< "$LAUNCH_OUTPUT"

for attempt in $(seq 1 30); do
  if adb shell pidof "$PACKAGE" >/dev/null 2>&1; then
    break
  fi
  sleep 1
done
adb shell pidof "$PACKAGE" >/dev/null
sleep 3

adb logcat -d -s AndroidRuntime:E > "$TEMP_ROOT/release-logcat.txt"
if grep -E 'FATAL EXCEPTION|Process: org.haziffe.dropsauce' "$TEMP_ROOT/release-logcat.txt"; then
  echo "Release APK crashed during startup" >&2
  exit 1
fi

adb shell dumpsys activity activities > "$TEMP_ROOT/activities.txt"
grep -E 'mResumedActivity|ResumedActivity' "$TEMP_ROOT/activities.txt" || true
adb shell am force-stop "$PACKAGE"
