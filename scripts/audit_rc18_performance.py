#!/usr/bin/env python3
"""RC18 declaration and executed-result gate; timing reports are diagnostic, not thresholds."""
import argparse
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(__file__).resolve().parents[1]
package = "org.koitharu.kotatsu.legado"
required = {
    "OnlineShelfPerformanceBaselineTest": ["shelfQueryAndSmartCountsBaseline"],
    "OnlineNovelShelfStoreTest": ["snapshotResolutionMatchesIndividualResolutionIncludingDuplicatesAndStaleSources"],
    "OnlineLibraryOverviewTest": ["singlePassResumeMatchesReferenceSortingAtShelfLimit"],
    "OnlineShelfOptimizationEquivalenceTest": ["singlePassCountsAndSelectionMatchReferenceAcrossCivilDayBoundaries", "optimizedQueryMatchesReferenceForUnicodeAndFilterCombinations"],
    "IllustrationLoadGateTest": ["sameKeySerializesAndOtherKeysRespectPermitLimit", "cancellationReleasesKeyAndPermitForWaitingCaller", "exceptionDoesNotRetainCoordinationState"],
    "IllustrationSamplingTest": ["preservesSmallImagesAndRoundsUpNonDivisibleDimensions", "rejectsInvalidDimensionsAndPixelBudget"],
    "OnlineCacheEvictionTest": ["noEvictionWhenBothBudgetsAllowWrite", "preservesDirectoryPriorityAndStableFilenameTieBreak", "optimizedPlanMatchesOriginalAcrossBudgetCombinations"],
    "OnlineProgressEvictionTest": ["belowCapAndReplacementDoNotParseTimestamps", "evictionParsesEachOtherRecordOnceAndPreservesTieOrder", "evictionMatchesPreviousPolicyForInsertionAndReplacement"],
}
parser = argparse.ArgumentParser()
parser.add_argument("--results", action="store_true")
args = parser.parse_args()
errors = []
expected = {(package + "." + cls, method) for cls, methods in required.items() for method in methods}
for cls, methods in required.items():
    path = root / "app/src/test/kotlin" / Path(*package.split(".")) / (cls + ".kt")
    found = set(re.findall(r"@Test\s+fun\s+(\w+)", path.read_text(encoding="utf-8")))
    if not set(methods) <= found:
        errors.append(f"{cls}: missing {sorted(set(methods)-found)}")
report = {"required_count": len(expected), "mode": "executed" if args.results else "declarations"}
if args.results:
    directory = root / "app/build/test-results/testGithubDebugUnitTest"
    outcomes = {}
    samples = []
    for path in sorted(directory.glob("TEST-*.xml")):
        suite = ET.parse(path).getroot()
        for case in suite.iter("testcase"):
            key = (case.get("classname"), case.get("name"))
            if key in expected:
                outcomes.setdefault(key, []).append("not_passed" if any(case.find(tag) is not None for tag in ("failure", "error", "skipped")) else "passed")
        if suite.get("name") == package + ".OnlineShelfPerformanceBaselineTest":
            samples.extend(re.findall(r"RC18_BASELINE size=(20|200) operation=(query|smart_counts) n=(\d+) median_ns=(\d+) p90_ns=(\d+)", "\n".join(x.text or "" for x in suite.iter("system-out"))))
    for key in sorted(expected):
        if outcomes.get(key) != ["passed"]:
            errors.append(f"Expected exactly one successful execution: {key}: {outcomes.get(key)}")
    sample_keys = [(s[0], s[1]) for s in samples]
    if sorted(sample_keys) != sorted((n, op) for n in ("20", "200") for op in ("query", "smart_counts")):
        errors.append("Missing or duplicate baseline samples")
    if any(int(n) != 50 or int(median) < 0 or int(p90) < int(median) for _, _, n, median, p90 in samples):
        errors.append("Invalid baseline timing records")
    report["passed_count"] = sum(outcomes.get(key) == ["passed"] for key in expected)
    report["baseline_host_only"] = [dict(zip(("size", "operation", "n", "median_ns", "p90_ns"), (int(a), b, int(c), int(d), int(e)))) for a,b,c,d,e in samples]
report["errors"] = errors
report["passed"] = not errors
out = root / "build" / ("rc18-performance-results.json" if args.results else "rc18-performance-audit.json")
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
print(json.dumps(report, indent=2))
raise SystemExit(bool(errors))
