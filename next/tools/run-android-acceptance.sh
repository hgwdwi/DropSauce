#!/usr/bin/env bash
set -Eeuo pipefail
mkdir -p next/acceptance
overall=0
{
    echo "EMULATOR_DNS1=$(adb shell getprop net.dns1 | tr -d '\\r')"
    echo "EMULATOR_DNS2=$(adb shell getprop net.dns2 | tr -d '\\r')"
    echo "--- raw.githubusercontent.com ---"
    adb shell toybox nslookup raw.githubusercontent.com || true
    echo "--- www.peppercarrot.com ---"
    adb shell toybox nslookup www.peppercarrot.com || true
} > next/acceptance/emulator-network-dns.log 2>&1
run_class() {
    local cls="$1" expected="$2"
    local out="next/acceptance/$cls"
    local timeout_seconds=240
    case "$cls" in
        MangaReaderUiTest|NovelReaderUiTest|MangaMainActivityUiTest|BrowseResultCardsUiTest|MihonHomeNavigationUiTest|BuiltInNovelSourceUiTest|MihonExtensionCatalogUiTest|MihonExtensionApkPreparationUiTest|MangaDiscoveryControlsUiTest|MangaChapterListControlsUiTest)
            timeout_seconds=300
            ;;
        MangaLiveNetworkTest|GoDaNativeLiveTest|GoDaNativeMainActivityLiveTest|NovelCatalogLiveTest)
            timeout_seconds=360
            ;;
    esac
    mkdir -p "$out"
    adb logcat -c
    local rc=0
    printf 'TEST_CLASS=%s TIMEOUT_SECONDS=%s\n' "$cls" "$timeout_seconds" | tee "$out/runner.log"
    timeout --signal=TERM --kill-after=15s "${timeout_seconds}s" ./gradlew -p next --no-daemon :app:connectedDebugAndroidTest \
        "-Pandroid.testInstrumentationRunnerArguments.class=io.github.hgwdwi.tsubakireader.next.$cls" \
        -Pandroid.testInstrumentationRunnerArguments.liveNetwork=true 2>&1 | tee "$out/gradle.log" || rc=$?
    adb logcat -d -s MangaAcceptance:I '*:S' > "$out/live-evidence.log" 2>&1 || true
    local reports="next/app/build/outputs/androidTest-results/connected/debug"
    if [[ -d "$reports" ]]; then cp -a "$reports" "$out/reports"; fi

    # Export app-private screenshots immediately; later test invocations may reinstall the app.
    local screenshot_dest="next/acceptance/screenshots"
    if [[ "$cls" == "MangaMainActivityUiTest" || "$cls" == "MihonHomeNavigationUiTest" ]]; then
        mkdir -p "$screenshot_dest"
        local screenshot_name screenshot_path
        if [[ "$cls" == "MangaMainActivityUiTest" ]]; then
            screenshot_name="manga-search-results"
            screenshot_path="$(sed -n "s/.*SCREENSHOT_SAVED name=${screenshot_name} path=\\([^ ]*\\) bytes=.*/\\1/p" "$out/live-evidence.log" | head -n 1)"
            if [[ -z "$screenshot_path" ]]; then
                echo "SCREENSHOT_PATH_MISSING=$screenshot_name" | tee -a "$out/runner.log"
                rc=1
            else
                adb exec-out run-as io.github.hgwdwi.tsubakireader.next cat "$screenshot_path" > "$screenshot_dest/$screenshot_name.png" || rc=1
                test -s "$screenshot_dest/$screenshot_name.png" || rc=1
            fi
        else
            for screenshot_name in library-default library-filter-expanded browse-overview browse-extensions browse-manga; do
                screenshot_path="$(sed -n "s/.*SCREENSHOT_SAVED name=${screenshot_name} path=\\([^ ]*\\) bytes=.*/\\1/p" "$out/live-evidence.log" | head -n 1)"
                if [[ -z "$screenshot_path" ]]; then
                    echo "SCREENSHOT_PATH_MISSING=$screenshot_name" | tee -a "$out/runner.log"
                    rc=1
                    continue
                fi
                adb exec-out run-as io.github.hgwdwi.tsubakireader.next cat "$screenshot_path" > "$screenshot_dest/$screenshot_name.png" || rc=1
                test -s "$screenshot_dest/$screenshot_name.png" || rc=1
            done
        fi
    fi
    # A successful Gradle task alone is not evidence that the requested class ran.
    python3 - "$out/reports" "$cls" "$expected" <<'PY' || rc=1
import pathlib, sys, xml.etree.ElementTree as ET
root, cls, expected = pathlib.Path(sys.argv[1]), sys.argv[2], int(sys.argv[3])
cases = []
for path in root.rglob("TEST-*.xml"):
    for case in ET.parse(path).iter("testcase"):
        if case.attrib.get("classname", "").endswith("." + cls):
            cases.append(case)
assert len(cases) == expected, f"{cls}: expected {expected}, got {len(cases)}"
assert all(not any(case.find(tag) is not None for tag in ("failure", "error", "skipped")) for case in cases), f"{cls}: non-passing cases"
print(f"{cls}: {len(cases)}/{expected} passed")
PY
    if [[ "$cls" == "NovelCatalogLiveTest" ]]; then
        test "$(grep -c 'LIVE_NOVEL_PACK id=' "$out/live-evidence.log" || true)" -eq 5 || rc=1
        grep -q 'LIVE_NOVEL_BUILTIN_PASS' "$out/live-evidence.log" || rc=1
        grep -q 'LIVE_NOVELIA_BUILTIN_PASS' "$out/live-evidence.log" || rc=1
        test "$(grep -c 'LIVE_NOVELIA_TRANSLATION_PASS selected=' "$out/live-evidence.log" || true)" -eq 4 || rc=1
        grep -q 'LIVE_NOVELIA_BILINGUAL_PASS' "$out/live-evidence.log" || rc=1
    fi
    if [[ "$cls" == "MangaLiveNetworkTest" ]]; then
        grep -q 'LIVE_INDEX entries=' "$out/live-evidence.log" || rc=1
        test "$(grep -c 'LIVE_RASTER page=' "$out/live-evidence.log" || true)" -eq 3 || rc=1
    fi
    if [[ "$cls" == "GoDaNativeLiveTest" ]]; then
        grep -q 'LIVE_GODA_NATIVE_PASS title=脑洞学生会 chapter=第179话' "$out/live-evidence.log" || rc=1
        grep -q 'verification=MANGA_ACCEPTANCE_PASSED' "$out/live-evidence.log" || rc=1
        grep -q 'enableGate=PASS third_party_executed=NO' "$out/live-evidence.log" || rc=1
    fi
    if [[ "$cls" == "MihonSourcePersistenceDeviceTest" ]]; then
        grep -q 'LIVE_MIHON_SOURCE_PERSISTENCE_PASS reopen=PASS disabled=PASS' "$out/live-evidence.log" || rc=1
    fi
    if [[ "$cls" == "MihonExtensionCatalogUiTest" ]]; then
        grep -q 'LIVE_CATALOG_UI_PASS total=' "$out/live-evidence.log" || rc=1
        grep -q 'third_party_executed=NO' "$out/live-evidence.log" || rc=1
    fi
    if [[ "$cls" == "MihonExtensionApkPreparationUiTest" ]]; then
        grep -q 'LIVE_MIHON_APK_PREPARE_PASS package=' "$out/live-evidence.log" || rc=1
        grep -q 'LIVE_MIHON_INSTALL_CONFIRM_CANCEL_PASS package=' "$out/live-evidence.log" || rc=1
        grep -q 'third_party_executed=NO' "$out/live-evidence.log" || rc=1
    fi
    printf '%s_EXIT=%s\n' "$cls" "$rc" | tee -a next/acceptance/RESULT.txt
    if [[ "$rc" != 0 ]]; then overall=1; fi
}
: > next/acceptance/RESULT.txt
run_class MangaDeviceFixtureTest 2
run_class MihonSourcePersistenceDeviceTest 1
run_class MihonExecutionPolicyDeviceTest 1
run_class LegadoRuleAndroidCompatibilityTest 1
run_class MangaReaderStoreTest 14
run_class MangaOfflineChapterStoreTest 4
run_class MangaReaderUiTest 8
run_class NovelReaderUiTest 3
run_class MangaMainActivityUiTest 1
run_class BrowseResultCardsUiTest 1
run_class MihonHomeNavigationUiTest 1
run_class BuiltInNovelSourceUiTest 1
run_class MihonExtensionCatalogUiTest 1
run_class MihonExtensionApkPreparationUiTest 1
run_class MangaDiscoveryControlsUiTest 3
run_class MangaChapterListControlsUiTest 1
run_class LibraryDatabaseTest 8
run_class MangaLiveNetworkTest 2
run_class GoDaNativeLiveTest 1
run_class GoDaNativeMainActivityLiveTest 1
run_class NovelCatalogLiveTest 1

printf 'OVERALL_EXIT=%s\n' "$overall" | tee -a next/acceptance/RESULT.txt
exit "$overall"
