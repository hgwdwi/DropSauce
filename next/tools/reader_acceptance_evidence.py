#!/usr/bin/env python3
"""Extract auditable reader benchmark data from one final Android test attempt.

Usage:
  python3 next/tools/reader_acceptance_evidence.py extract <MangaReaderUiTest directory> --output evidence.json
  python3 next/tools/reader_acceptance_evidence.py compare baseline.json candidate.json --output comparison.json

A failing test/suite produces JSON for diagnosis but never a successful validation exit.
No network, APK installation or third-party execution is performed by this utility.
"""
from __future__ import annotations

import argparse
import json
import os
from pathlib import Path
import re
import sys
import xml.etree.ElementTree as ET

READER_CLASS = "io.github.hgwdwi.tsubakireader.next.MangaReaderUiTest"
LONG = "MANGA_READER_PERF"
FLICK = "MANGA_READER_FLICK_PERF"
BOUNDARY = "MANGA_READER_BOUNDARY_PERF"
CASE_NAMES = {
    LONG: "continuousReaderEmitsColdAndWarmHundredPagePerformanceEvidence",
    FLICK: "continuousReaderRemainsResponsiveDuringRapidFlickBursts",
    BOUNDARY: "webtoonBoundaryWarmsFirstPageWithoutAdvancingResumeOrLoadingThirdChapter",
}
COMMON = {"api", "pages"}
MEMORY = {"peakReservedUnits", "maxReservedUnits", "peakNativePssKb", "peakTotalPssKb", "composedImages"}
FIELDS = {
    LONG: COMMON | MEMORY | {"firstPaintMs", "coldP50Ms", "coldP95Ms", "warmP50Ms", "warmP95Ms",
                            "requestsAfterCold", "requestsAfterWarm"},
    FLICK: COMMON | MEMORY | {"flicks", "reachedPage", "gestureDispatchMs", "settleMs", "requests",
                             "warmRevisitRequests"},
    BOUNDARY: COMMON | {"warmRequestStartedMs", "cacheReadMs", "targetPageRequestsBefore",
                         "targetPageRequestsAfter", "nextChapterLoads", "thirdChapterLoads",
                         "nextChapterProgressEvents", "nextChapterTransitions"},
}
FLICK_TARGET_FIELDS = {"warmRevisitPageRequestsBefore", "warmRevisitPageRequestsAfter"}
ANSI = re.compile(r"\x1b\[[0-9;]*[A-Za-z]")


def parse_record(line: str, marker: str) -> dict | None:
    # A model name can contain spaces. Match only real metric records, not a runner's
    # missing-evidence warning or a shell command echo.
    line = ANSI.sub("", line)
    match = re.search(r"(?<!\w)" + re.escape(marker) + r" device=(.*?) api=([0-9]+)(?=\s|$)(.*)$", line)
    if not match:
        return None
    device, api, suffix = match.groups()
    if not device.strip():
        raise ValueError("blank device model")
    result = {"device": device.strip(), "api": int(api)}
    for token in suffix.strip().split():
        field = re.fullmatch(r"([A-Za-z][A-Za-z0-9]*)=([0-9]+)", token)
        if not field:
            raise ValueError("malformed metric token: " + token)
        key, value = field.groups()
        if key in result:
            raise ValueError("duplicate metric field: " + key)
        result[key] = int(value)
    allowed = FIELDS[marker] | (FLICK_TARGET_FIELDS if marker == FLICK else set())
    actual = result.keys() - {"device"}
    if not FIELDS[marker] <= actual or not actual <= allowed:
        raise ValueError("missing/unknown fields: " + str(sorted(FIELDS[marker] - actual)) + " / " +
                         str(sorted(actual - allowed)))
    return result


def validate_record(marker: str, data: dict, precise_revisit: bool = False) -> list[str]:
    errors = []
    def check(ok, message):
        if not ok:
            errors.append(message)
    check(data["api"] > 0, "invalid SDK API")
    if marker != BOUNDARY:
        check(0 < data["peakReservedUnits"] <= data["maxReservedUnits"], "bitmap reservation exceeds budget")
        check(data["peakNativePssKb"] > 0 and data["peakTotalPssKb"] > 0, "missing positive PSS measurement")
    if marker == LONG:
        check(data["pages"] == 100, "unexpected 100-page workload")
        check(data["coldP50Ms"] <= data["coldP95Ms"] and data["warmP50Ms"] <= data["warmP95Ms"],
              "invalid latency percentile ordering")
        check(0 < data["requestsAfterCold"] <= data["requestsAfterWarm"], "invalid request counters")
        check(0 < data["composedImages"] < 12, "100-page composition retention outside limit")
    elif marker == FLICK:
        check(data["pages"] == 120 and data["flicks"] == 10, "unexpected rapid-flick workload")
        check(6 <= data["reachedPage"] <= data["pages"], "rapid-flick forward progress out of bounds")
        check(0 < data["requests"] <= data["pages"] and data["warmRevisitRequests"] >= data["requests"],
              "invalid rapid-flick request counters")
        check(0 < data["composedImages"] < 20, "rapid-flick composition retention outside limit")
        present = FLICK_TARGET_FIELDS & data.keys()
        check(not present or present == FLICK_TARGET_FIELDS, "incomplete page-specific revisit counters")
        if precise_revisit:
            check(present == FLICK_TARGET_FIELDS, "page-specific cache revisit evidence required")
        if present == FLICK_TARGET_FIELDS:
            check(data["warmRevisitPageRequestsBefore"] > 0 and
                  data["warmRevisitPageRequestsBefore"] == data["warmRevisitPageRequestsAfter"],
                  "revisiting the decoded target page issued another source request")
    else:
        check(data["pages"] == 12, "unexpected boundary workload")
        check(data["targetPageRequestsBefore"] == data["targetPageRequestsAfter"] == 1,
              "next-chapter first-page encoded cache was not reused")
        check(data["nextChapterLoads"] == 1 and data["thirdChapterLoads"] == 0,
              "chapter prewarming exceeded one adjacent chapter")
        check(data["nextChapterProgressEvents"] == data["nextChapterTransitions"] == 0,
              "speculative prewarming advanced resume state")
    return errors


def case_results(suite: Path) -> tuple[dict[str, bool], list[str]]:
    cases: dict[str, bool] = {}
    errors = []
    for path in sorted((suite / "reports").rglob("TEST-*.xml")):
        try:
            for case in ET.parse(path).iter("testcase"):
                if case.get("classname") != READER_CLASS:
                    continue
                name = case.get("name", "")
                if not name:
                    errors.append(str(path.name) + ": unnamed case")
                    continue
                passed = all(case.find(tag) is None for tag in ("failure", "error", "skipped"))
                # Aggregate XML copies do not inflate coverage; a failure always wins.
                cases[name] = cases.get(name, True) and passed
        except (ET.ParseError, OSError) as error:
            errors.append(str(path.name) + ": " + str(error))
    return cases, errors


def final_attempt_logs(suite: Path, case_name: str) -> list[Path]:
    # Gradle may preserve per-test logcat even when the class-level logcat was
    # truncated or the instrumentation stream was not printed to the console.
    # Never read reports-attempt1 or gradle-attempt1.log after an ADB retry.
    paths = sorted((suite / "reports").rglob("logcat-*" + case_name + "*.txt"))
    paths += [suite / "live-evidence.log"]
    retry_log = suite / "gradle-retry.log"
    runner = suite / "runner.log"
    retried = retry_log.exists() or (
        runner.exists() and "ANDROID_DEVICE_OFFLINE_RETRY=1" in runner.read_text(errors="replace")
    )
    if retried:
        paths.append(retry_log)
    else:
        paths.append(suite / "gradle.log")
    return [path for path in paths if path.is_file()]


def extract(suite: Path, expected_tests: int, require_boundary: bool, precise_revisit: bool) -> dict:
    cases, xml_errors = case_results(suite)
    required = [LONG, FLICK] + ([BOUNDARY] if require_boundary else [])
    suite_issues = list(xml_errors)
    if len(cases) < expected_tests:
        suite_issues.append(f"expected at least {expected_tests} distinct test cases, found {len(cases)}")
    nonpassing = [name for name, passed in sorted(cases.items()) if not passed]
    if nonpassing:
        suite_issues.append("non-passing test cases: " + ", ".join(nonpassing))
    for marker in required:
        if cases.get(CASE_NAMES[marker]) is not True:
            suite_issues.append(CASE_NAMES[marker] + ": missing/non-passing XML")
    benchmarks = {}
    for marker in required:
        name = CASE_NAMES[marker]
        item_errors = []
        found: dict[str, dict] = {}
        for path in final_attempt_logs(suite, name):
            try:
                for line in path.read_text(errors="replace").splitlines():
                    record = parse_record(line, marker)
                    if record is not None:
                        key = json.dumps(record, sort_keys=True)
                        found.setdefault(key, {"metrics": record, "sources": set()})["sources"].add(
                            str(path.relative_to(suite)))
            except (ValueError, OSError) as error:
                item_errors.append(str(path.relative_to(suite)) + ": " + str(error))
        if len(found) != 1:
            item_errors.append(f"expected one distinct metric record; found {len(found)}")
        if cases.get(name) is not True:
            item_errors.append("corresponding test did not pass in the final XML")
        metrics, sources = None, []
        if len(found) == 1:
            item = next(iter(found.values()))
            metrics = item["metrics"]
            sources = sorted(item["sources"])
            item_errors.extend(validate_record(marker, metrics, precise_revisit))
        benchmarks[marker] = {
            "test": name, "passed": not item_errors, "errors": item_errors,
            "metrics": metrics, "sources": sources,
        }
    identities = {(b["metrics"]["device"], b["metrics"]["api"])
                  for b in benchmarks.values() if b["metrics"] is not None}
    if len(identities) > 1:
        suite_issues.append("benchmark records disagree on device/API")
    suite_passed = not suite_issues
    benchmarks_passed = all(b["passed"] for b in benchmarks.values()) and len(identities) == 1
    return {
        "schema_version": 1,
        "provenance": {
            "github_sha": os.environ.get("GITHUB_SHA"),
            "github_run_id": os.environ.get("GITHUB_RUN_ID"),
            "github_run_attempt": os.environ.get("GITHUB_RUN_ATTEMPT"),
        },
        "status": "PASS_READER_SUITE_AND_BENCHMARKS" if suite_passed and benchmarks_passed else "DIAGNOSTIC_ONLY",
        "suite_passed": suite_passed, "benchmarks_passed": benchmarks_passed,
        "expected_test_count": expected_tests, "distinct_test_count": len(cases),
        "passed_test_count": sum(cases.values()), "suite_issues": suite_issues,
        "benchmarks": benchmarks,
        "limitations": [
            "Benchmark measurements are one emulator sample, not a physical-device speedup claim.",
            "Warm-pass request deltas are request counts, not a measured cache-hit rate.",
            "Reader-suite evidence alone does not prove the complete Android acceptance matrix passed.",
        ],
    }


COMPARISON_FIELDS = {
    LONG: ("firstPaintMs", "coldP50Ms", "coldP95Ms", "warmP50Ms", "warmP95Ms",
           "requestsAfterCold", "requestsAfterWarm", "peakReservedUnits", "peakNativePssKb", "peakTotalPssKb"),
    FLICK: ("reachedPage", "gestureDispatchMs", "settleMs", "requests",
            "warmRevisitRequests", "peakReservedUnits", "peakNativePssKb", "peakTotalPssKb"),
    BOUNDARY: ("warmRequestStartedMs", "cacheReadMs", "targetPageRequestsAfter", "nextChapterLoads"),
}


def compare(baseline: dict, candidate: dict) -> dict:
    comparisons = {}
    for marker, fields in COMPARISON_FIELDS.items():
        a = baseline.get("benchmarks", {}).get(marker, {})
        b = candidate.get("benchmarks", {}).get(marker, {})
        x, y = a.get("metrics"), b.get("metrics")
        if not (a.get("passed") and b.get("passed") and x and y):
            continue
        identity = ["device", "api", "pages"] + (["flicks"] if marker == FLICK else [])
        if marker != BOUNDARY:
            identity.append("maxReservedUnits")
        if any(x.get(key) != y.get(key) for key in identity):
            comparisons[marker] = {"comparable": False, "reason": "different device/API/workload/budget"}
            continue
        comparisons[marker] = {
            "comparable": True, "identity": {key: x[key] for key in identity},
            "metrics": {key: {"baseline": x[key], "candidate": y[key], "delta": y[key] - x[key]}
                        for key in fields},
        }
        if marker == LONG:
            comparisons[marker]["warm_additional_requests"] = {
                "baseline": x["requestsAfterWarm"] - x["requestsAfterCold"],
                "candidate": y["requestsAfterWarm"] - y["requestsAfterCold"],
            }
    core_comparable = all(comparisons.get(marker, {}).get("comparable") for marker in (LONG, FLICK))
    qualified = (baseline.get("status") == "PASS_READER_SUITE_AND_BENCHMARKS" and
                 candidate.get("status") == "PASS_READER_SUITE_AND_BENCHMARKS" and core_comparable)
    return {
        "schema_version": 1,
        "status": "COMPARABLE_SINGLE_RUNS" if qualified else "DIAGNOSTIC_ONLY",
        "baseline_status": baseline.get("status"), "candidate_status": candidate.get("status"),
        "baseline_provenance": baseline.get("provenance"), "candidate_provenance": candidate.get("provenance"),
        "comparisons": comparisons,
        "limitations": [
            "Compare like emulator API/device/workload only. This is not a statistical speedup claim.",
            "Rapid flicks may reach different pages; inspect reachedPage alongside elapsed time and requests.",
            "Complete end-to-end Android acceptance and repeated measurements are separate requirements.",
        ],
    }


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    ex = sub.add_parser("extract")
    ex.add_argument("suite_dir", type=Path)
    ex.add_argument("--expected-tests", type=int, default=20)
    ex.add_argument("--require-boundary", action="store_true")
    ex.add_argument("--require-target-cache-evidence", action="store_true")
    ex.add_argument("--output", type=Path, required=True)
    comp = sub.add_parser("compare")
    comp.add_argument("baseline", type=Path)
    comp.add_argument("candidate", type=Path)
    comp.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    if args.command == "extract":
        result = extract(args.suite_dir, args.expected_tests, args.require_boundary,
                         args.require_target_cache_evidence)
        passed = result["status"] == "PASS_READER_SUITE_AND_BENCHMARKS"
    else:
        result = compare(json.loads(args.baseline.read_text()), json.loads(args.candidate.read_text()))
        passed = result["status"] == "COMPARABLE_SINGLE_RUNS"
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(result, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    print("READER_ACCEPTANCE_EVIDENCE=" + result["status"])
    return 0 if passed else 1


if __name__ == "__main__":
    sys.exit(main())
