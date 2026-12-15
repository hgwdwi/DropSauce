#!/usr/bin/env bash
set -Eeuo pipefail
mkdir -p next/acceptance
overall=0
: > next/acceptance/RESULT.txt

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

# A disconnected Gradle invocation can leave its instrumentation process running.
# Isolate attempts before clearing the buffer; use a unique marker even if logcat
# retains old data. Never accept screenshots or live evidence from another attempt.
prepare_attempt() {
    local marker="$1"
    wait_for_android_device || return 1
    timeout 15s adb shell am force-stop io.github.hgwdwi.tsubakireader.next.test || return 1
    timeout 15s adb shell am force-stop io.github.hgwdwi.tsubakireader.next || return 1
    adb logcat -G 8M >/dev/null 2>&1 || true
    adb logcat -c >/dev/null 2>&1 || true
    timeout 15s adb shell log -p i -t MangaAcceptance "ACCEPTANCE_ATTEMPT_BEGIN=$marker" || return 1
}

capture_attempt() {
    local marker="$1" output="$2"
    : > "$output"
    timeout 20s adb logcat -d -s MangaAcceptance:I '*:S' > "${output}.raw" 2>&1 || return 1
    # Only lines following the exact current attempt boundary count as evidence.
    awk -v marker="ACCEPTANCE_ATTEMPT_BEGIN=$marker" '
        index($0, marker) { seen++; active=1; next }
        active { print }
        END { if (seen != 1) exit 1 }
    ' "${output}.raw" > "$output"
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
timeout --signal=TERM --kill-after=15s 600s ./gradlew -p next --no-daemon :app:assembleDebug :app:assembleDebugAndroidTest 2>&1 | tee next/acceptance/preflight-build.log || preflight_rc=$?
if [[ "$preflight_rc" != 0 ]] && grep -Eq 'Could not (find|resolve|download)|429 Too Many Requests|503 Service Unavailable' next/acceptance/preflight-build.log; then
    echo "DEPENDENCY_PREFLIGHT_RETRY=1" | tee -a next/acceptance/RESULT.txt
    sleep 15
    preflight_rc=0
    timeout --signal=TERM --kill-after=15s 600s ./gradlew -p next --no-daemon --refresh-dependencies :app:assembleDebug :app:assembleDebugAndroidTest 2>&1 | tee next/acceptance/preflight-build-retry.log || preflight_rc=$?
fi
if [[ "$preflight_rc" != 0 ]]; then
    printf 'PREFLIGHT_BUILD_EXIT=%s\nDEVICE_MATRIX=NOT_RUN\nOVERALL_EXIT=1\n' "$preflight_rc" | tee -a next/acceptance/RESULT.txt
    exit 1
fi
echo "PREFLIGHT_BUILD_EXIT=0" | tee -a next/acceptance/RESULT.txt
run_class() {
    local cls="$1" expected="$2"
    local out="next/acceptance/$cls"
    local timeout_seconds=240
    case "$cls" in
        MangaReaderUiTest|MangaMainActivityUiTest|BrowseResultCardsUiTest|MihonHomeNavigationUiTest|BuiltInNovelSourceUiTest|MihonExtensionCatalogUiTest|MihonCopy20ExtensionCatalogLiveTest|MihonExtensionApkPreparationUiTest|MangaDiscoveryControlsUiTest|MangaChapterListControlsUiTest)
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
    local marker="$cls-$-$RANDOM-1"
    if prepare_attempt "$marker"; then
        timeout --signal=TERM --kill-after=15s "${timeout_seconds}s" ./gradlew -p next --no-daemon :app:connectedDebugAndroidTest \
            "-Pandroid.testInstrumentationRunnerArguments.class=io.github.hgwdwi.tsubakireader.next.$cls" \
            -Pandroid.testInstrumentationRunnerArguments.liveNetwork=true 2>&1 | tee "$out/gradle.log" || rc=$?
        if ! capture_attempt "$marker" "$out/live-evidence.log"; then
            echo "ANDROID_EVIDENCE_CAPTURE_FAILED=1" | tee -a "$out/runner.log"
            rc=1
        fi
    else
        echo "ANDROID_DEVICE_NOT_READY_BEFORE_TEST=1" | tee -a "$out/runner.log" "$out/gradle.log"
        : > "$out/live-evidence.log"
        rc=1
    fi

    # Android Emulator occasionally drops its ADB transport during APK uninstall/reinstall.
    # Retry only when Gradle records that exact infrastructure signature; assertion, network,
    # and application failures remain hard failures. Keep the first attempt as audit evidence.
    if [[ "$rc" != 0 ]] && grep -q 'adb: device offline' "$out/gradle.log"; then
        cp -f "$out/gradle.log" "$out/gradle-attempt1.log"
        cp -f "$out/live-evidence.log" "$out/live-evidence-attempt1.log"
        if [[ -f "$out/live-evidence.log.raw" ]]; then cp -f "$out/live-evidence.log.raw" "$out/live-evidence-attempt1.log.raw"; fi
        if [[ -d "$reports" ]]; then
            rm -rf "$out/reports-attempt1"
            cp -a "$reports" "$out/reports-attempt1"
        fi
        echo "ANDROID_DEVICE_OFFLINE_RETRY=1" | tee -a "$out/runner.log"
        marker="$cls-$-$RANDOM-2"
        if prepare_attempt "$marker"; then
            local retry_rc=0
            rm -rf "$reports"
            timeout --signal=TERM --kill-after=15s "${timeout_seconds}s" ./gradlew -p next --no-daemon :app:connectedDebugAndroidTest \
                "-Pandroid.testInstrumentationRunnerArguments.class=io.github.hgwdwi.tsubakireader.next.$cls" \
                -Pandroid.testInstrumentationRunnerArguments.liveNetwork=true 2>&1 | tee "$out/gradle-retry.log" || retry_rc=$?
            if ! capture_attempt "$marker" "$out/live-evidence.log"; then
                echo "ANDROID_EVIDENCE_CAPTURE_FAILED=1" | tee -a "$out/runner.log"
                retry_rc=1
            fi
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
    if [[ "$cls" == "MangaMainActivityUiTest" || "$cls" == "MihonHomeNavigationUiTest" ]]; then
        mkdir -p "$screenshot_dest"
        python3 - "$out/live-evidence.log" "$screenshot_dest" "$cls" <<'PY' || rc=1
import base64, pathlib, re, struct, sys
log_path, destination, cls = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2]), sys.argv[3]
expected = {
    "MangaMainActivityUiTest": ["manga-search-results", "manga-source-acceptance-manager"],
    "MihonHomeNavigationUiTest": [
        "library-default", "library-populated-grid", "library-populated-list",
        "library-filter-expanded", "browse-overview", "browse-extensions", "browse-manga",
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
    python3 - "$out/reports" "$cls" "$expected" <<'PY' || rc=1
import pathlib, sys, xml.etree.ElementTree as ET
root, cls, expected = pathlib.Path(sys.argv[1]), sys.argv[2], int(sys.argv[3])
cases = []
for path in root.rglob("TEST-*.xml"):
    for case in ET.parse(path).iter("testcase"):
        if case.attrib.get("classname", "").endswith("." + cls):
            cases.append(case)
assert len(cases) == expected, f"{cls}: expected {expected}, got {len(cases)}"
bad = []
for case in cases:
    for tag in ("failure", "error", "skipped"):
        problem = case.find(tag)
        if problem is not None:
            bad.append(case.attrib.get("name", "<unknown>"))
            print(f"{cls}.{case.attrib.get('name')}: {tag}: {problem.attrib.get('message', '')}")
            print((problem.text or "")[:5000])
assert not bad, f"{cls}: non-passing cases: {', '.join(bad)}"
print(f"{cls}: {len(cases)}/{expected} passed")
PY
    if [[ "$cls" == "NovelCatalogLiveTest" ]]; then
        test "$(grep -Ec 'LIVE_LK_PUBLIC_BOOK_(PASS|NOT_PASSED) .*enabled=false search_verified=NO' "$out/live-evidence.log" || true)" -eq 1 || rc=1
        test "$(grep -Ec 'LIVE_LK_SEARCH_(PASS|NOT_PASSED) .*enabled=false' "$out/live-evidence.log" || true)" -eq 1 || rc=1
        test "$(grep -Ec 'LIVE_LK_EXPANDED_TOC_(PASS|NOT_PASSED) .*enabled=false' "$out/live-evidence.log" || true)" -eq 1 || rc=1
        test "$(grep -c 'LIVE_NOVEL_PACK id=' "$out/live-evidence.log" || true)" -eq 5 || rc=1
        test "$(grep -c 'LIVE_NOVEL_RULE_AUDIT id=' "$out/live-evidence.log" || true)" -eq 5 || rc=1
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
    printf '%s_EXIT=%s\n' "$cls" "$rc" | tee -a next/acceptance/RESULT.txt
    if [[ "$rc" != 0 ]]; then overall=1; fi
}
run_class MangaDeviceFixtureTest 2
run_class MihonSourcePersistenceDeviceTest 1
run_class MihonExecutionPolicyDeviceTest 1
run_class LegadoRuleAndroidCompatibilityTest 1
run_class MangaReaderStoreTest 15
run_class MangaOfflineChapterStoreTest 4
run_class MangaReaderUiTest 8
run_class MangaMainActivityUiTest 6
run_class BrowseResultCardsUiTest 3
run_class MihonHomeNavigationUiTest 1
run_class BuiltInNovelSourceUiTest 1
run_class MihonExtensionCatalogUiTest 1
run_class MihonCopy20ExtensionCatalogLiveTest 1
run_class MihonExtensionApkPreparationUiTest 1
run_class MangaDiscoveryControlsUiTest 3
run_class MangaChapterListControlsUiTest 1
run_class LibraryDatabaseTest 7
run_class MangaLiveNetworkTest 4
run_class NativeMangaMainActivityLiveTest 1
run_class GoDaNativeLiveTest 1
run_class DumanwuNativeLiveTest 1
run_class ShenshiNativeLiveTest 1
run_class GoDaNativeMainActivityLiveTest 1
run_class NovelCatalogLiveTest 2

printf 'OVERALL_EXIT=%s\n' "$overall" | tee -a next/acceptance/RESULT.txt
exit "$overall"
