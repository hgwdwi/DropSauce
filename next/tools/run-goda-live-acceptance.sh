#!/usr/bin/env bash
set -Eeuo pipefail

mkdir -p next/acceptance/goda-live
EVIDENCE_ROOT="next/acceptance/goda-live"
EVIDENCE_LOG="$EVIDENCE_ROOT/live-evidence.log"
GRADLE_LOG="$EVIDENCE_ROOT/gradle.log"
RESULT_ROOT="next/app/build/outputs/androidTest-results/connected/debug"
EXTENSION_PACKAGE="eu.kanade.tachiyomi.extension.zh.baozimhorg"
SOURCE_NAME="GoDa漫画"

capture_emulator_evidence() {
  local rc=$?
  adb logcat -d -s MangaAcceptance:I '*:S' > "$EVIDENCE_LOG" 2>&1 || true
  printf 'LIVE_RUNNER_EXIT=%s\n' "$rc" >> "$EVIDENCE_LOG"
}
trap capture_emulator_evidence EXIT

: "${APPROVED_SHA256:?APPROVED_SHA256 is required}"
: "${SEARCH_KEYWORD:?SEARCH_KEYWORD is required}"
: "${EXPECTED_TITLE:?EXPECTED_TITLE is required}"
: "${CHAPTER_TITLE:?CHAPTER_TITLE is required}"

[[ "$APPROVED_SHA256" =~ ^[0-9a-f]{64}$ ]] || {
  echo "APPROVED_SHA256 must be a lowercase 64-character SHA-256"
  exit 1
}

adb logcat -c

run_instrumented_test() {
  local label="$1"
  local test_class="$2"
  shift 2

  rm -rf "$RESULT_ROOT"
  ./gradlew -p next --no-daemon :app:connectedDebugAndroidTest \
    "-Pandroid.testInstrumentationRunnerArguments.class=$test_class" \
    "-Pandroid.testInstrumentationRunnerArguments.extensionPackage=$EXTENSION_PACKAGE" \
    "-Pandroid.testInstrumentationRunnerArguments.extensionSha256=$APPROVED_SHA256" \
    "-Pandroid.testInstrumentationRunnerArguments.sourceName=$SOURCE_NAME" \
    "-Pandroid.testInstrumentationRunnerArguments.keyword=$SEARCH_KEYWORD" \
    "-Pandroid.testInstrumentationRunnerArguments.expectedTitle=$EXPECTED_TITLE" \
    "-Pandroid.testInstrumentationRunnerArguments.chapterTitle=$CHAPTER_TITLE" \
    "$@" \
    2>&1 | tee -a "$GRADLE_LOG"

  test -d "$RESULT_ROOT"
  local destination="$EVIDENCE_ROOT/test-results/$label"
  mkdir -p "$destination"
  cp -a "$RESULT_ROOT"/. "$destination"/
}

# Engine-level validation: exact APK hash, extension loading, search, chapter,
# three distinct decoded pages, source persistence, and private-APK cleanup.
run_instrumented_test \
  "engine" \
  "io.github.hgwdwi.tsubakireader.next.MihonLiveExtensionTest" \
  "-Pandroid.testInstrumentationRunnerArguments.liveExtension=true"

# Full user-facing Compose UI validation: catalog download, hash-gated install,
# search, exact chapter, three reader pages, progress restore, and UI uninstall.
run_instrumented_test \
  "app-ui" \
  "io.github.hgwdwi.tsubakireader.next.MihonLiveAppUiTest" \
  "-Pandroid.testInstrumentationRunnerArguments.liveAppUi=true"

# Flush emulator logcat before assertions; the EXIT trap also preserves logs on early failure.
capture_emulator_evidence

python3 - <<'PY'
import pathlib
import xml.etree.ElementTree as ET

root = pathlib.Path("next/acceptance/goda-live/test-results")
expected = {
    "engine": "MihonLiveExtensionTest",
    "app-ui": "MihonLiveAppUiTest",
}
for label, class_name in expected.items():
    cases = []
    for path in (root / label).rglob("TEST-*.xml"):
        for case in ET.parse(path).iter("testcase"):
            if case.attrib.get("classname", "").endswith("." + class_name):
                cases.append(case)
    assert len(cases) == 1, (
        f"{label}: expected exactly one {class_name}, found {len(cases)}"
    )
    assert not any(
        case.find(tag) is not None
        for case in cases
        for tag in ("failure", "error", "skipped")
    ), f"{label}: {class_name} did not pass"
    print(f"{class_name}: 1/1 passed")
PY

grep -q 'LIVE_MIHON_PIPELINE_PASS pages=3 reload=PASS' "$EVIDENCE_LOG"
grep -q 'LIVE_MIHON_SOURCE_PERSISTENCE_PASS reopen=PASS disabled=PASS database=APP' "$EVIDENCE_LOG"
grep -q "LIVE_APP_UI_EXTENSION_LOADED package=$EXTENSION_PACKAGE version=1.6.40 sha256=$APPROVED_SHA256" "$EVIDENCE_LOG"
grep -q 'LIVE_APP_UI_CHAPTER_OPEN_PASS' "$EVIDENCE_LOG"
grep -q 'LIVE_APP_UI_READER_PASS pages=3 mode=LTR' "$EVIDENCE_LOG"
grep -q 'LIVE_APP_UI_PROGRESS_RESTORE_PASS page=3' "$EVIDENCE_LOG"
grep -q 'LIVE_APP_UI_UNINSTALL_PASS apk_deleted=PASS history_retained=PASS disabled=PASS' "$EVIDENCE_LOG"

printf '%s\n' \
  'RESULT=PASS' \
  'ENGINE_TEST=PASS' \
  'APP_UI_TEST=PASS' \
  'THIRD_PARTY_EXECUTION=COMPLETED_IN_DISPOSABLE_EMULATOR' \
  > "$EVIDENCE_ROOT/RESULT.txt"
