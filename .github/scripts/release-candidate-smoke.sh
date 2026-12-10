#!/usr/bin/env bash
set -Eeuo pipefail

WORKSPACE="${GITHUB_WORKSPACE:-$PWD}"
APK="$WORKSPACE/app/build/outputs/apk/github/release/app-github-release.apk"
TEMP_ROOT="${RUNNER_TEMP:-${TMPDIR:-/tmp}}"
PACKAGE="org.haziffe.dropsauce"
LAUNCH_ACTIVITY="$PACKAGE/org.koitharu.kotatsu.main.ui.MainActivity"
LOGCAT="$TEMP_ROOT/release-logcat.txt"
ACTIVITIES="$TEMP_ROOT/activities.txt"

test -s "$APK"
adb wait-for-device
adb logcat -c
adb install -r "$APK"

# This app declares a Leanback launcher entry rather than the standard LAUNCHER category.
# Use the activity identified by aapt's leanback-launchable-activity output.
if ! LAUNCH_OUTPUT="$(adb shell am start -W -n "$LAUNCH_ACTIVITY" 2>&1)"; then
  printf 'Activity launch command failed for %s:\n%s\n' "$LAUNCH_ACTIVITY" "$LAUNCH_OUTPUT" >&2
  adb logcat -d -s AndroidRuntime:E > "$LOGCAT" || true
  cat "$LOGCAT" >&2 || true
  exit 1
fi
printf '%s\n' "$LAUNCH_OUTPUT"
if ! grep -q 'Status: ok' <<< "$LAUNCH_OUTPUT"; then
  echo "Android did not report a successful activity launch" >&2
  adb logcat -d -s AndroidRuntime:E > "$LOGCAT" || true
  cat "$LOGCAT" >&2 || true
  exit 1
fi

APP_PID=""
for attempt in $(seq 1 30); do
  APP_PID="$(adb shell pidof "$PACKAGE" 2>/dev/null | tr -d '\r' || true)"
  if [[ -n "$APP_PID" ]]; then
    break
  fi
  sleep 1
done

sleep 3
adb logcat -d -s AndroidRuntime:E > "$LOGCAT"
if grep -E 'FATAL EXCEPTION|Process: org.haziffe.dropsauce' "$LOGCAT"; then
  echo "Release APK crashed during startup" >&2
  exit 1
fi
if [[ -z "$APP_PID" ]]; then
  echo "Release APK installed and launch command returned, but the app process did not remain alive" >&2
  cat "$LOGCAT" >&2 || true
  exit 1
fi

adb shell dumpsys activity activities > "$ACTIVITIES"
grep -E 'mResumedActivity|topResumedActivity|ResumedActivity' "$ACTIVITIES" || true
adb shell am force-stop "$PACKAGE"
