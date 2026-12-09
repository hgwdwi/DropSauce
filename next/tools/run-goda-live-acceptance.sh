#!/usr/bin/env bash
set -Eeuo pipefail

mkdir -p next/acceptance/goda-live
EVIDENCE_LOG="next/acceptance/goda-live/live-evidence.log"
GRADLE_LOG="next/acceptance/goda-live/gradle.log"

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

adb logcat -c

./gradlew -p next --no-daemon :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=io.github.hgwdwi.tsubakireader.next.MihonLiveExtensionTest \
  -Pandroid.testInstrumentationRunnerArguments.liveExtension=true \
  -Pandroid.testInstrumentationRunnerArguments.extensionPackage=eu.kanade.tachiyomi.extension.zh.baozimhorg \
  -Pandroid.testInstrumentationRunnerArguments.extensionSha256="$APPROVED_SHA256" \
  -Pandroid.testInstrumentationRunnerArguments.sourceName='GoDa漫画' \
  -Pandroid.testInstrumentationRunnerArguments.keyword="$SEARCH_KEYWORD" \
  -Pandroid.testInstrumentationRunnerArguments.expectedTitle="$EXPECTED_TITLE" \
  -Pandroid.testInstrumentationRunnerArguments.chapterTitle="$CHAPTER_TITLE" \
  2>&1 | tee "$GRADLE_LOG"

# Flush emulator logcat before assertions; the EXIT trap also preserves logs on early failure.
capture_emulator_evidence

python3 - <<'PY'
import pathlib
import xml.etree.ElementTree as ET

root = pathlib.Path("next/app/build/outputs/androidTest-results/connected/debug")
cases = []
for path in root.rglob("TEST-*.xml"):
    for case in ET.parse(path).iter("testcase"):
        if case.attrib.get("classname", "").endswith(".MihonLiveExtensionTest"):
            cases.append(case)

assert len(cases) == 1, f"Expected exactly one live Mihon test, found {len(cases)}"
assert not any(
    case.find(tag) is not None
    for case in cases
    for tag in ("failure", "error", "skipped")
), "Live Mihon test did not pass"
print("MihonLiveExtensionTest: 1/1 passed")
PY

grep -q 'LIVE_MIHON_PIPELINE_PASS pages=3 reload=PASS' "$EVIDENCE_LOG"
grep -q 'LIVE_MIHON_SOURCE_PERSISTENCE_PASS reopen=PASS disabled=PASS' "$EVIDENCE_LOG"
printf '%s\n' 'RESULT=PASS' 'THIRD_PARTY_EXECUTION=COMPLETED_IN_DISPOSABLE_EMULATOR' > next/acceptance/goda-live/RESULT.txt
