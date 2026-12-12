#!/usr/bin/env bash
set -Eeuo pipefail

mkdir -p next/acceptance/goda-live
EVIDENCE_LOG="next/acceptance/goda-live/live-evidence.log"
ENGINE_LOG="next/acceptance/goda-live/engine-evidence.log"
UI_LOG="next/acceptance/goda-live/app-ui-evidence.log"
ENGINE_GRADLE_LOG="next/acceptance/goda-live/engine-gradle.log"
UI_GRADLE_LOG="next/acceptance/goda-live/app-ui-gradle.log"
ENGINE_RESULT="next/acceptance/goda-live/engine-test-result.xml"
UI_RESULT="next/acceptance/goda-live/app-ui-test-result.xml"
CURRENT_LOG="$ENGINE_LOG"

capture_emulator_evidence() {
  local rc=$?
  adb logcat -d -s MangaAcceptance:I MangaUiSearch:I '*:S' > "$CURRENT_LOG" 2>&1 || true
  cat "$ENGINE_LOG" "$UI_LOG" > "$EVIDENCE_LOG" 2>/dev/null || true
  printf 'LIVE_RUNNER_EXIT=%s\n' "$rc" >> "$EVIDENCE_LOG"
}
trap capture_emulator_evidence EXIT

: "${APPROVED_SHA256:?APPROVED_SHA256 is required}"
: "${SEARCH_KEYWORD:?SEARCH_KEYWORD is required}"
: "${EXPECTED_TITLE:?EXPECTED_TITLE is required}"
: "${CHAPTER_TITLE:?CHAPTER_TITLE is required}"

assert_test_result() {
  local suffix="$1"
  local destination="$2"
  python3 - "$suffix" "$destination" <<'PY'
import pathlib
import sys
import xml.etree.ElementTree as ET

suffix, destination = sys.argv[1], sys.argv[2]
root = pathlib.Path("next/app/build/outputs/androidTest-results/connected/debug")
matches = []
for path in root.rglob("TEST-*.xml"):
    for case in ET.parse(path).iter("testcase"):
        if case.attrib.get("classname", "").endswith(suffix):
            matches.append((path, case))
assert len(matches) == 1, f"Expected exactly one test for {suffix}, found {len(matches)}"
path, case = matches[0]
assert not any(case.find(tag) is not None for tag in ("failure", "error", "skipped")), f"{suffix} did not pass"
pathlib.Path(destination).write_bytes(path.read_bytes())
print(f"{suffix}: 1/1 passed")
PY
}

adb logcat -c

# Runtime/source-engine acceptance. This installs and cleans the exact approved APK.
./gradlew -p next --no-daemon :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=io.github.hgwdwi.tsubakireader.next.MihonLiveExtensionTest \
  -Pandroid.testInstrumentationRunnerArguments.liveExtension=true \
  -Pandroid.testInstrumentationRunnerArguments.extensionPackage=eu.kanade.tachiyomi.extension.zh.baozimhorg \
  -Pandroid.testInstrumentationRunnerArguments.extensionSha256="$APPROVED_SHA256" \
  -Pandroid.testInstrumentationRunnerArguments.sourceName='GoDa漫画' \
  -Pandroid.testInstrumentationRunnerArguments.keyword="$SEARCH_KEYWORD" \
  -Pandroid.testInstrumentationRunnerArguments.expectedTitle="$EXPECTED_TITLE" \
  -Pandroid.testInstrumentationRunnerArguments.chapterTitle="$CHAPTER_TITLE" \
  2>&1 | tee "$ENGINE_GRADLE_LOG"

assert_test_result ".MihonLiveExtensionTest" "$ENGINE_RESULT"
adb logcat -d -s MangaAcceptance:I MangaUiSearch:I '*:S' > "$ENGINE_LOG"
adb logcat -c

# Full user-facing app UI acceptance. The UI test installs only after the exact SHA is shown and matched.
CURRENT_LOG="$UI_LOG"
./gradlew -p next --no-daemon :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=io.github.hgwdwi.tsubakireader.next.MihonLiveAppUiTest \
  -Pandroid.testInstrumentationRunnerArguments.liveAppUi=true \
  -Pandroid.testInstrumentationRunnerArguments.extensionPackage=eu.kanade.tachiyomi.extension.zh.baozimhorg \
  -Pandroid.testInstrumentationRunnerArguments.extensionSha256="$APPROVED_SHA256" \
  -Pandroid.testInstrumentationRunnerArguments.sourceName='GoDa漫画' \
  -Pandroid.testInstrumentationRunnerArguments.keyword="$SEARCH_KEYWORD" \
  -Pandroid.testInstrumentationRunnerArguments.expectedTitle="$EXPECTED_TITLE" \
  -Pandroid.testInstrumentationRunnerArguments.chapterTitle="$CHAPTER_TITLE" \
  2>&1 | tee "$UI_GRADLE_LOG"

assert_test_result ".MihonLiveAppUiTest" "$UI_RESULT"
adb logcat -d -s MangaAcceptance:I MangaUiSearch:I '*:S' > "$UI_LOG"
adb logcat -c
cat "$ENGINE_LOG" "$UI_LOG" > "$EVIDENCE_LOG"
trap - EXIT

grep -q 'LIVE_MIHON_PIPELINE_PASS pages=3 reload=PASS' "$ENGINE_LOG"
grep -q 'LIVE_MIHON_CLEANUP_PASS uninstall=PASS private_apk_deleted=PASS prepared_apk_deleted=PASS' "$ENGINE_LOG"
grep -q 'LIVE_APP_UI_INSTALL_CONFIRMATION_PASS package=' "$UI_LOG"
grep -q 'LIVE_APP_UI_READER_PASS pages=3 mode=LTR' "$UI_LOG"
grep -q 'LIVE_APP_UI_PROGRESS_RESTORE_PASS page=3' "$UI_LOG"
grep -q 'LIVE_APP_UI_UNINSTALL_PASS apk_deleted=PASS history_retained=PASS disabled=PASS' "$UI_LOG"

printf '%s\n' \
  'RESULT=PASS' \
  'ENGINE_ACCEPTANCE=PASS' \
  'APP_UI_ACCEPTANCE=PASS' \
  'THIRD_PARTY_EXECUTION=COMPLETED_IN_DISPOSABLE_EMULATOR' \
  > next/acceptance/goda-live/RESULT.txt
