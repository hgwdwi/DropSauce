#!/usr/bin/env bash
set -Eeuo pipefail
mkdir -p next/acceptance
collect_evidence() {
    local status=$?
    trap - EXIT
    adb logcat -d -s MangaAcceptance:I '*:S' > next/acceptance/live-evidence.log 2>&1 || true
    printf 'GRADLE_OR_EVIDENCE_EXIT=%s\n' "$status" > next/acceptance/RESULT.txt
    exit "$status"
}
trap collect_evidence EXIT
adb logcat -c
./gradlew -p next --no-daemon :app:connectedDebugAndroidTest \
    -Pandroid.testInstrumentationRunnerArguments.class=io.github.hgwdwi.tsubakireader.next.MangaDeviceFixtureTest,io.github.hgwdwi.tsubakireader.next.MangaReaderStoreTest,io.github.hgwdwi.tsubakireader.next.MangaLiveNetworkTest \
    -Pandroid.testInstrumentationRunnerArguments.liveNetwork=true 2>&1 | tee next/acceptance/gradle.log
adb logcat -d -s MangaAcceptance:I '*:S' > next/acceptance/live-evidence.log
grep -q 'LIVE_INDEX entries=' next/acceptance/live-evidence.log
test "$(grep -c 'LIVE_RASTER page=' next/acceptance/live-evidence.log)" -eq 3
