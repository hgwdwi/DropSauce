#!/usr/bin/env bash
set -Eeuo pipefail
mkdir -p next/acceptance
overall=0
: > next/acceptance/RESULT.txt
# Validate the evidence parser offline before any Android test is run.
python3 next/tools/test_reader_acceptance_evidence.py

wait_for_android_device() {
    local deadline=$((SECONDS + 60))
    timeout --signal=TERM --kill-after=5s 30s adb wait-for-device >/dev/null 2>&1 || true
    while (( SECONDS < deadline )); do
        local state boot
        state="$(adb get-state 2>/dev/null || true)"
        if [[ "$state" == "device" ]]; then
            boot="$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
            if [[ "$boot" == "1" ]]; then return 0; fi
        fi
        sleep 2
    done
    echo "ANDROID_DEVICE_READY_TIMEOUT state=$(adb get-state 2>/dev/null || true)" >&2
    return 1
}

if ! wait_for_android_device; then
    echo "Android emulator did not reach online/boot-completed state" >&2
    exit 1
fi

{
    echo "EMULATOR_DNS1=$(adb shell getprop net.dns1 | tr -d '\\r')"
    echo "EMULATOR_DNS2=$(adb shell getprop net.dns2 | tr -d '\\r')"
    echo "--- raw.githubusercontent.com ---"
    adb shell toybox nslookup raw.githubusercontent.com || true
    echo "--- www.peppercarrot.com ---"
    adb shell toybox nslookup www.peppercarrot.com || true
} > next/acceptance/emulator-network-dns.log 2>&1
# Build both APKs once before executing the device matrix. A repository outage
# is a blocked run, not 24 failed application tests. Preserve both attempts.
preflight_rc=0
timeout --signal=TERM --kill-after=15s 1500s ./gradlew -p next --no-daemon :app:assembleDebug :app:assembleDebugAndroidTest 2>&1 | tee next/acceptance/preflight-build.log || preflight_rc=$?
if [[ "$preflight_rc" != 0 ]] && grep -Eq 'Could not (find|resolve|download)|429 Too Many Requests|503 Service Unavailable' next/acceptance/preflight-build.log; then
    echo "DEPENDENCY_PREFLIGHT_RETRY=1" | tee -a next/acceptance/RESULT.txt
    sleep 15
    preflight_rc=0
    timeout --signal=TERM --kill-after=15s 1500s ./gradlew -p next --no-daemon --refresh-dependencies :app:assembleDebug :app:assembleDebugAndroidTest 2>&1 | tee next/acceptance/preflight-build-retry.log || preflight_rc=$?
fi
if [[ "$preflight_rc" != 0 ]]; then
    printf 'PREFLIGHT_BUILD_EXIT=%s\nDEVICE_MATRIX=NOT_RUN\nOVERALL_EXIT=1\n' "$preflight_rc" | tee -a next/acceptance/RESULT.txt
    exit 1
fi
echo "PREFLIGHT_BUILD_EXIT=0" | tee -a next/acceptance/RESULT.txt
run_class() {
    local selector="$1" expected="$2"
    local cls="${selector%%#*}"
    local method=""
    if [[ "$selector" == *#* ]]; then method="${selector#*#}"; fi
    local out="next/acceptance/$cls"
    if [[ -n "$method" ]]; then out="$out-$method"; fi
    local -a extra_runner_args=()
    if [[ -n "${3:-}" ]]; then
        extra_runner_args+=("-Pandroid.testInstrumentationRunnerArguments.${3}")
    fi
    local timeout_seconds=240
    case "$cls" in
        MangaReaderUiTest|MangaMainActivityUiTest|MangaProcessDeathRestoreVerificationTest|BrowseResultCardsUiTest|MihonHomeNavigationUiTest|BuiltInNovelSourceUiTest|MihonExtensionCatalogUiTest|MihonCopy20ExtensionCatalogLiveTest|MihonExtensionApkPreparationUiTest|MangaDiscoveryControlsUiTest|MangaChapterListControlsUiTest)
            timeout_seconds=300
            ;;
        MangaLiveNetworkTest|NativeMangaMainActivityLiveTest|GoDaNativeLiveTest|DumanwuNativeLiveTest|ShenshiNativeLiveTest|GoDaNativeMainActivityLiveTest|NovelCatalogLiveTest)
            timeout_seconds=360
            ;;
    esac
    mkdir -p "$out"
    local reports="next/app/build/outputs/androidTest-results/connected/debug"
    local rc=0
    # Never count XML from a previous class or an aborted run as current evidence.
    rm -rf "$reports" "$out/reports"
    printf 'TEST_CLASS=%s TIMEOUT_SECONDS=%s\n' "$cls" "$timeout_seconds" | tee "$out/runner.log"
    if ! wait_for_android_device; then
        echo "ANDROID_DEVICE_NOT_READY_BEFORE_TEST=1" | tee -a "$out/runner.log"
    fi
    adb logcat -G 8M >/dev/null 2>&1 || true
    adb logcat -c >/dev/null 2>&1 || true
    timeout --signal=TERM --kill-after=15s "${timeout_seconds}s" ./gradlew -p next --no-daemon :app:connectedDebugAndroidTest \
        "-Pandroid.testInstrumentationRunnerArguments.class=io.github.hgwdwi.tsubakireader.next.$selector" \
        -Pandroid.testInstrumentationRunnerArguments.liveNetwork=true "${extra_runner_args[@]}" 2>&1 | tee "$out/gradle.log" || rc=$?
    adb logcat -d -s MangaAcceptance:I '*:S' > "$out/live-evidence.log" 2>&1 || true

    # Android Emulator occasionally drops its ADB transport during APK uninstall/reinstall.
    # Retry only when Gradle records that exact infrastructure signature; assertion, network,
    # and application failures remain hard failures. Keep the first attempt as audit evidence.
    if [[ "$rc" != 0 ]] && grep -q 'adb: device offline' "$out/gradle.log"; then
        cp -f "$out/gradle.log" "$out/gradle-attempt1.log"
        cp -f "$out/live-evidence.log" "$out/live-evidence-attempt1.log"
        if [[ -d "$reports" ]]; then
            rm -rf "$out/reports-attempt1"
            cp -a "$reports" "$out/reports-attempt1"
        fi
        echo "ANDROID_DEVICE_OFFLINE_RETRY=1" | tee -a "$out/runner.log"
        if wait_for_android_device; then
            adb logcat -c >/dev/null 2>&1 || true
            local retry_rc=0
            rm -rf "$reports"
            timeout --signal=TERM --kill-after=15s "${timeout_seconds}s" ./gradlew -p next --no-daemon :app:connectedDebugAndroidTest \
                "-Pandroid.testInstrumentationRunnerArguments.class=io.github.hgwdwi.tsubakireader.next.$selector" \
                -Pandroid.testInstrumentationRunnerArguments.liveNetwork=true "${extra_runner_args[@]}" 2>&1 | tee "$out/gradle-retry.log" || retry_rc=$?
            adb logcat -d -s MangaAcceptance:I '*:S' > "$out/live-evidence.log" 2>&1 || true
            rc=$retry_rc
        else
            echo "ANDROID_DEVICE_OFFLINE_RETRY_FAILED=1" | tee -a "$out/runner.log"
        fi
    fi
    if [[ -d "$reports" ]]; then
        rm -rf "$out/reports"
        cp -a "$reports" "$out/reports"
    fi

    # Reassemble PNG screenshots from bounded logcat chunks; do not rely on run-as after instrumentation.
    local screenshot_dest="next/acceptance/screenshots"
    if [[ -z "$method" && ( "$cls" == "MangaMainActivityUiTest" || "$cls" == "MihonHomeNavigationUiTest" ) ]]; then
        mkdir -p "$screenshot_dest"
        python3 - "$out/live-evidence.log" "$screenshot_dest" "$cls" <<'PY' || rc=1
import base64, pathlib, re, struct, sys
log_path, destination, cls = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2]), sys.argv[3]
expected = {
    "MangaMainActivityUiTest": ["manga-search-results", "manga-source-acceptance-manager"],
    "MihonHomeNavigationUiTest": [
        "library-default", "library-filter-expanded", "browse-overview",
        "browse-extensions", "browse-manga",
    ],
}[cls]
pattern = re.compile(r"SCREENSHOT_CHUNK name=(\S+) part=(\d+)/(\d+) data=([A-Za-z0-9+/=]+)")
collected = {}
for line in log_path.read_text(errors="replace").splitlines():
    match = pattern.search(line)
    if not match:
        continue
    name, part_text, total_text, payload = match.groups()
    part, total = int(part_text), int(total_text)
    entry = collected.setdefault(name, {"total": total, "parts": {}})
    assert entry["total"] == total, f"{name}: inconsistent chunk total"
    assert part not in entry["parts"], f"{name}: duplicate chunk {part}"
    entry["parts"][part] = payload
for name in expected:
    assert name in collected, f"{name}: no screenshot chunks found"
    entry = collected[name]
    total, parts = entry["total"], entry["parts"]
    assert total > 0 and set(parts) == set(range(1, total + 1)), f"{name}: missing screenshot chunks"
    png = base64.b64decode("".join(parts[i] for i in range(1, total + 1)), validate=True)
    assert png.startswith(bytes((137, 80, 78, 71, 13, 10, 26, 10))), f"{name}: invalid PNG signature"
    assert len(png) >= 24, f"{name}: PNG is truncated"
    width, height = struct.unpack(">II", png[16:24])
    assert width > 0 and height > 0, f"{name}: invalid dimensions"
    output = destination / f"{name}.png"
    output.write_bytes(png)
    print(f"SCREENSHOT_EXPORTED={name} SIZE={width}x{height} BYTES={len(png)} CHUNKS={total}")
PY
    fi
    # A successful Gradle task alone is not evidence that the requested class ran.
    python3 - "$out/reports" "$cls" "$method" "$expected" <<'PY' || rc=1
import pathlib, sys, xml.etree.ElementTree as ET
root, cls, method, expected = pathlib.Path(sys.argv[1]), sys.argv[2], sys.argv[3], int(sys.argv[4])
cases = []
for path in root.rglob("TEST-*.xml"):
    for case in ET.parse(path).iter("testcase"):
        if case.attrib.get("classname", "").endswith("." + cls) and (not method or case.attrib.get("name") == method):
            cases.append(case)
names = {case.attrib.get("name", "") for case in cases}
names.discard("")
assert len(names) >= expected, f"{cls}: expected at least {expected} distinct cases, got {len(names)}"
nonpassing = sorted({case.attrib.get("name", "") for case in cases
                     if any(case.find(tag) is not None for tag in ("failure", "error", "skipped"))})
assert not nonpassing, f"{cls}: non-passing cases {nonpassing}"
required = {
    "MangaReaderStoreTest": {"speculativeRequestsReserveOneDownloadSlotForVisiblePages"},
    "MangaPageLoadSchedulerTest": {"prefetchWarmsNextThenPreviousThenFartherWithoutIncludingCurrentPage"},
    "MangaReaderUiTest": {"continuousReaderEmitsColdAndWarmHundredPagePerformanceEvidence",
                         "continuousReaderRemainsResponsiveDuringRapidFlickBursts",
                         "webtoonBoundaryWarmsFirstPageWithoutAdvancingResumeOrLoadingThirdChapter"},
}
assert method or required.get(cls, set()) <= names, f"{cls}: missing required regressions {required.get(cls, set()) - names}"
print(f"{cls}: {len(names)} distinct cases passed (minimum {expected})")
PY
    if [[ "$cls" == "NovelCatalogLiveTest" ]]; then
        test "$(grep -c 'LIVE_NOVEL_PACK id=' "$out/live-evidence.log" || true)" -eq 5 || rc=1
        if ! grep -q 'LIVE_NOVEL_BUILTIN_PASS' "$out/live-evidence.log" && \
           ! grep -Eq 'LIVE_NOVEL_BUILTIN_EXTERNAL_BLOCKED stage=(BASE_URL|SEARCH|DETAIL|TOC|CONTENT) reason=timeout enabled=false third_party_executed=NO' "$out/live-evidence.log"; then
            rc=1
        fi
    fi
    if [[ "$cls" == "MangaLiveNetworkTest" ]]; then
        grep -q 'LIVE_INDEX entries=' "$out/live-evidence.log" || rc=1
        test "$(grep -c 'LIVE_RASTER page=' "$out/live-evidence.log" || true)" -eq 3 || rc=1
        grep -q 'LIVE_NATIVE_COPY_PASS ' "$out/live-evidence.log" || rc=1
        grep -q 'LIVE_NATIVE_RELA_PASS ' "$out/live-evidence.log" || rc=1
        test "$(grep -c 'LIVE_NATIVE_COPY_RASTER page=' "$out/live-evidence.log" || true)" -eq 3 || rc=1
        test "$(grep -c 'LIVE_NATIVE_RELA_RASTER page=' "$out/live-evidence.log" || true)" -eq 3 || rc=1
    fi
    if [[ "$cls" == "NativeMangaMainActivityLiveTest" ]]; then
        grep -q 'MAIN_ACTIVITY_COPY_RELA_ROUTING_PASS count=2' "$out/live-evidence.log" || rc=1
        test "$(grep -c 'MAIN_ACTIVITY_NATIVE_ROUTE_PASS source=.*resultCards=[1-9].*disabled=true' "$out/live-evidence.log" || true)" -eq 2 || rc=1
    fi
    if [[ "$cls" == "GoDaNativeLiveTest" ]]; then
        grep -q 'LIVE_GODA_NATIVE_PASS title=脑洞学生会 chapter=第179话' "$out/live-evidence.log" || rc=1
        grep -q 'verification=MANGA_ACCEPTANCE_PASSED' "$out/live-evidence.log" || rc=1
        grep -q 'enableGate=PASS third_party_executed=NO' "$out/live-evidence.log" || rc=1
    fi
    if [[ "$cls" == "DumanwuNativeLiveTest" ]]; then
        grep -q 'LIVE_DUMANWU_NATIVE_PASS ' "$out/live-evidence.log" || rc=1
        grep -q 'verification=MANGA_ACCEPTANCE_PASSED' "$out/live-evidence.log" || rc=1
        grep -q 'enableGate=PASS third_party_executed=NO' "$out/live-evidence.log" || rc=1
    fi
    if [[ "$cls" == "ShenshiNativeLiveTest" ]]; then
        if grep -q 'LIVE_SHENSHI_NATIVE_PASS ' "$out/live-evidence.log"; then
            echo "SHENSHI_RUNTIME_ACCEPTANCE=PASS" | tee -a next/acceptance/RESULT.txt
        elif grep -q 'LIVE_SHENSHI_EXTERNAL_BLOCKED status=403 server=cloudflare acceptance=NOT_PASSED enabled=false' "$out/live-evidence.log"; then
            echo "SHENSHI_RUNTIME_ACCEPTANCE=BLOCKED_EXTERNAL" | tee -a next/acceptance/RESULT.txt
        else
            echo "SHENSHI_RUNTIME_ACCEPTANCE=UNEXPECTED_FAILURE" | tee -a next/acceptance/RESULT.txt
            rc=1
        fi
    fi
    if [[ "$cls" == "MihonSourcePersistenceDeviceTest" ]]; then
        grep -q 'LIVE_MIHON_SOURCE_PERSISTENCE_PASS reopen=PASS disabled=PASS' "$out/live-evidence.log" || rc=1
    fi
    if [[ "$cls" == "MihonExtensionCatalogUiTest" ]]; then
        grep -q 'LIVE_CATALOG_UI_PASS total=' "$out/live-evidence.log" || rc=1
        grep -q 'third_party_executed=NO' "$out/live-evidence.log" || rc=1
    fi
    if [[ "$cls" == "MihonCopy20ExtensionCatalogLiveTest" ]]; then
        grep -q 'LIVE_COPY20_CATALOG_PASS store=TheNano' "$out/live-evidence.log" || rc=1
        grep -q 'signer=PINNED nsfw=VISIBLE apk_downloaded=NO third_party_executed=NO' "$out/live-evidence.log" || rc=1
    fi
    if [[ "$cls" == "MihonExtensionApkPreparationUiTest" ]]; then
        grep -q 'LIVE_MIHON_APK_PREPARE_PASS package=' "$out/live-evidence.log" || rc=1
        grep -q 'LIVE_MIHON_INSTALL_CONFIRM_CANCEL_PASS package=' "$out/live-evidence.log" || rc=1
        grep -q 'third_party_executed=NO' "$out/live-evidence.log" || rc=1
    fi
    if [[ "$cls" == "MangaReaderUiTest" && -z "$method" ]]; then
        # Always retain structured evidence, even when an unrelated test failed.
        # The parser ties each benchmark to its passing final XML test case and
        # checks final per-test logcat when logcat/Gradle streams are incomplete.
        python3 next/tools/reader_acceptance_evidence.py extract "$out" \
            --expected-tests "$expected" --require-boundary --require-target-cache-evidence \
            --output "$out/reader-performance.json" | tee -a "$out/runner.log" || rc=1
    fi
    printf '%s_EXIT=%s\n' "$cls" "$rc" | tee -a next/acceptance/RESULT.txt
    if [[ "$rc" != 0 ]]; then overall=1; fi
}
run_process_death_pair() {
    local out="next/acceptance/MangaProcessDeathPair"
    local app_id="io.github.hgwdwi.tsubakireader.next"
    local app_apk="next/app/build/outputs/apk/debug/app-debug.apk"
    local test_apk="next/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
    local selectors="io.github.hgwdwi.tsubakireader.next.MangaProcessDeathAcceptanceSuite"
    local instrumentation=""
    local rc=0
    mkdir -p "$out"
    rm -rf "$out/reports"
    printf 'TEST_PAIR=MangaProcessDeathAcceptanceSuite TIMEOUT_SECONDS=360\n' | tee "$out/runner.log"
    if ! wait_for_android_device; then
        echo "ANDROID_DEVICE_NOT_READY_BEFORE_PROCESS_DEATH_PAIR=1" | tee -a "$out/runner.log"
        rc=1
    fi

    # Gradle's connectedAndroidTest lifecycle may remove the target APK after a test task.
    # Install both APKs explicitly and invoke AndroidJUnitRunner directly so the target package
    # and its Room/offline data remain installed when the host shell performs force-stop/relaunch.
    if [[ "$rc" == 0 ]]; then
        adb install -r "$app_apk" > "$out/install-app.log" 2>&1 || rc=$?
    fi
    if [[ "$rc" == 0 ]]; then
        adb install -r "$test_apk" > "$out/install-test.log" 2>&1 || rc=$?
    fi
    if [[ "$rc" == 0 ]]; then
        instrumentation="$(adb shell pm list instrumentation | tr -d '\r' | awk -v target="(target=$app_id)" 'index($0, target) > 0 { sub(/^instrumentation:/, ""); sub(/ .*/, ""); print; exit }')"
        if [[ -z "$instrumentation" ]]; then
            echo "PROCESS_DEATH_INSTRUMENTATION_NOT_FOUND target=$app_id" | tee -a "$out/runner.log"
            adb shell pm list instrumentation > "$out/instrumentations.log" 2>&1 || true
            rc=1
        fi
    fi

    adb logcat -G 8M >/dev/null 2>&1 || true
    adb logcat -c >/dev/null 2>&1 || true
    if [[ "$rc" == 0 ]]; then
        timeout --signal=TERM --kill-after=15s 360s adb shell am instrument -w -r \
            -e class "$selectors" \
            -e liveNetwork true \
            -e mangaProcessDeathPhase prepare \
            -e mangaProcessDeathVerifyPhase pre-force-stop \
            "$instrumentation" 2>&1 | tee "$out/gradle.log" || rc=$?
    fi
    adb logcat -d -s MangaAcceptance:I '*:S' > "$out/live-evidence.log" 2>&1 || true
    if [[ "$rc" == 0 ]] && grep -Fq 'OK (9 tests)' "$out/gradle.log" && \
       grep -q 'startupRestoreRetriesAfterFailedManualChapterOpen' "$out/gradle.log" && \
       grep -q 'mangaSearchSerializesDuplicateSubmitsBeforeNetworkCompletion' "$out/gradle.log" && \
       grep -q 'builtInCopyAndRelaSourcesAreSeededDisabledUntilTheirOwnAcceptancePasses' "$out/gradle.log" && \
       grep -q 'builtInNativeApiSourcesAreClearlyIdentifiedInSourceManager' "$out/gradle.log" && \
       grep -q 'builtInShenshiSourceIsSeededDisabledUntilItsOwnAcceptancePasses' "$out/gradle.log" && \
       grep -q 'builtInShenshiSourceIsClearlyIdentifiedInSourceManager' "$out/gradle.log" && \
       grep -q 'mangaAcceptanceToolsLiveInSourceManagerAndUseChineseStatusLabels' "$out/gradle.log" && \
       grep -q 'zz_nativeSourceFlowsThroughSearchDetailReaderAndProgressResume' "$out/gradle.log" && \
       grep -q 'forceStoppedProcessRebuildsTheExactOfflineReaderSessionFromRoom' "$out/gradle.log" && \
       ! grep -Eq 'FAILURES!!!|INSTRUMENTATION_FAILED|INSTRUMENTATION_ABORTED' "$out/gradle.log"; then
        echo "MANGA_PROCESS_DEATH_PAIR_TESTS=9/9_PASS" | tee -a "$out/runner.log"
    else
        echo "MANGA_PROCESS_DEATH_PAIR_TESTS=FAIL" | tee -a "$out/runner.log"
        rc=1
    fi
    printf 'MangaProcessDeathPair_EXIT=%s\n' "$rc" | tee -a next/acceptance/RESULT.txt
    if [[ "$rc" != 0 ]]; then overall=1; fi
}
run_class MangaDeviceFixtureTest 2
run_class MihonSourcePersistenceDeviceTest 1
run_class MihonExecutionPolicyDeviceTest 1
run_class LegadoRuleAndroidCompatibilityTest 1
run_class MangaReaderStoreTest 25
run_class MangaPageLoadSchedulerTest 5
run_class MangaImageDecoderTest 6
run_class MangaOfflineChapterStoreTest 4
run_class MangaReaderUiTest 20
run_process_death_pair
pair_out="next/acceptance/MangaProcessDeathPair"
if grep -q "MANGA_FORCE_STOP_PREPARED .*offline=YES" "$pair_out/live-evidence.log" &&
   grep -q "MANGA_PROCESS_RESUME_RESTORE_PASS .*mode=LTR offline=YES" "$pair_out/live-evidence.log"; then
    app_id="io.github.hgwdwi.tsubakireader.next"
    adb shell am start -W -n "$app_id/.MainActivity" > "$pair_out/force-stop-prelaunch.log" 2>&1 || overall=1
    old_pid=""
    for _ in $(seq 1 20); do
        old_pid="$(adb shell pidof "$app_id" 2>/dev/null | tr -d '\r' || true)"
        [[ -n "$old_pid" ]] && break
        sleep 1
    done
    if [[ -z "$old_pid" ]]; then
        echo "MANGA_OS_FORCE_STOP_PRECONDITION=FAIL old_pid=missing" | tee -a next/acceptance/RESULT.txt
        overall=1
    else
        adb logcat -c >/dev/null 2>&1 || true
        adb shell am force-stop "$app_id"
        stopped_pid=""
        for _ in $(seq 1 15); do
            stopped_pid="$(adb shell pidof "$app_id" 2>/dev/null | tr -d '\r' || true)"
            [[ -z "$stopped_pid" ]] && break
            sleep 1
        done
        if [[ -n "$stopped_pid" ]]; then
            echo "MANGA_OS_FORCE_STOP_TERMINATION=FAIL old_pid=$old_pid remaining_pid=$stopped_pid" | tee -a next/acceptance/RESULT.txt
            overall=1
        else
            echo "MANGA_OS_FORCE_STOP_TERMINATION=PASS old_pid=$old_pid new_process_required=YES" | tee -a next/acceptance/RESULT.txt
            adb shell am start -W -n "$app_id/.MainActivity" > "$pair_out/force-stop-relaunch.log" 2>&1 || overall=1
            relaunched_pid=""
            for _ in $(seq 1 30); do
                relaunched_pid="$(adb shell pidof "$app_id" 2>/dev/null | tr -d '\r' || true)"
                [[ -n "$relaunched_pid" ]] && break
                sleep 1
            done
            restored=0
            for _ in $(seq 1 45); do
                adb logcat -d -s MangaAcceptance:I '*:S' > "$pair_out/post-force-stop-live-evidence.log" 2>&1 || true
                if grep -q "MANGA_PROCESS_RESUME_RESTORE_PASS .*page=1 offline=true" "$pair_out/post-force-stop-live-evidence.log"; then
                    restored=1
                    break
                fi
                sleep 1
            done
            if [[ -z "$relaunched_pid" || "$restored" != 1 ]]; then
                echo "MANGA_OS_FORCE_STOP_RESTORE=FAIL relaunched_pid=${relaunched_pid:-missing}" | tee -a next/acceptance/RESULT.txt
                overall=1
            else
                ui_dump="/sdcard/manga-reader-process-death.xml"
                ui_pass=0
                for _ in $(seq 1 30); do
                    adb shell uiautomator dump "$ui_dump" >/dev/null 2>&1 || true
                    adb shell cat "$ui_dump" > "$pair_out/post-force-stop-ui.xml" 2>/dev/null || true
                    if grep -q 'content-desc="第 2 页"' "$pair_out/post-force-stop-ui.xml" &&
                       grep -q 'text="2 / 3"' "$pair_out/post-force-stop-ui.xml"; then
                        ui_pass=1
                        break
                    fi
                    sleep 1
                done
                if [[ "$ui_pass" == 1 ]]; then
                    echo "MANGA_OS_FORCE_STOP_RESTORE=PASS page=2/3 mode=LTR offline=YES" | tee -a next/acceptance/RESULT.txt
                    adb shell input keyevent 4 >/dev/null 2>&1 || true
                    sleep 2
                else
                    echo "MANGA_OS_FORCE_STOP_RESTORE=FAIL ui_page_not_confirmed" | tee -a next/acceptance/RESULT.txt
                    overall=1
                fi
            fi
        fi
    fi
else
    echo "MANGA_PROCESS_RESUME_PRECHECK=FAIL" | tee -a next/acceptance/RESULT.txt
    overall=1
fi
run_class BrowseResultCardsUiTest 1
run_class MihonHomeNavigationUiTest 1
run_class BuiltInNovelSourceUiTest 1
run_class MihonExtensionCatalogUiTest 1
run_class MihonCopy20ExtensionCatalogLiveTest 1
run_class MihonExtensionApkPreparationUiTest 1
run_class MangaDiscoveryControlsUiTest 3
run_class MangaChapterListControlsUiTest 1
run_class LibraryDatabaseTest 12
run_class MangaLiveNetworkTest 4
run_class NativeMangaMainActivityLiveTest 1
run_class GoDaNativeLiveTest 1
run_class DumanwuNativeLiveTest 1
run_class ShenshiNativeLiveTest 1
run_class GoDaNativeMainActivityLiveTest 1
run_class NovelCatalogLiveTest 1

printf 'OVERALL_EXIT=%s\n' "$overall" | tee -a next/acceptance/RESULT.txt
exit "$overall"
