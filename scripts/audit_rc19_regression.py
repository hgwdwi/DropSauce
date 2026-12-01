#!/usr/bin/env python3
"""RC19 regression declarations and executed JVM results; never implies device execution."""
import argparse
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(__file__).resolve().parents[1]
prefix = "org.koitharu.kotatsu."
jvm = {
    "backup.local.domain.BackupStagingTest": [
        "failedProviderReadLeavesOnlyOwnedStageForCleanup",
        "interruptedCopyFailsAndOwnedStageIsReleased"
    ],
    "legado.LegacyShelfCompatibilityTest": [
        "literalLegacyRegistryLoadsWithoutRewritingBytes",
        "emptyLabelsRemainReadableByOldStrictSchemaButNonemptyLabelsDoNot",
        "unsupportedRegistryVersionCannotBeOverwrittenByMutation"
    ],
    "legado.LegadoCookieJarTest": [
        "clearingOneSourceAndItsPersistenceDoesNotClearAnother"
    ],
    "legado.LegadoRedirectPolicyTest": [
        "rejectsAmbiguousRawUrlCharactersAndOriginChanges"
    ],
    "legado.OnlineNovelPortableBackupTest": [
        "retryAfterShelfOnlyRestorePreservesLocalLabelsAndMergesBookmarksOnce",
        "rejectedBookmarkBatchDoesNotPartiallyWrite"
    ],
    "legado.OnlineNovelSessionTest": [
        "cancelledNonCooperativeLoaderCannotPublishOrCacheChapter"
    ],
    "legado.ReaderLibraryIntegrationTest": [
        "cachedIllustratedChapterRestoresExactImageAnchorAfterDirectoryReorder",
        "staleSourceIsExcludedFromContinueEvenWithCachedCheckpoint"
    ],
    "reader.ui.ComicQuickNavigationTest": [
        "emptyOrChangingPageCountHasSafeInitialValue"
    ],
    "stats.domain.ReadingCalendarIntegrationTest": [
        "timerIntervalsAndNativePagesShareOneCalendarGoalAcrossMidnight",
        "discontinuousOnlineTimerCannotAddPhantomReadingTime"
    ]
}
android = {
    "backup.local.domain.BackupPreflightInstrumentedTest": [
        "rejectsPathLikeEntriesAndTruncatedArchives",
        "rejectsCentralMetadataThatDiffersFromValidStreamingEntry",
        "reviewedStagingRejectsChangedProviderBytesBeforeSelection",
        "validStoredEntryAlsoPassesMetadataComparison"
    ],
    "core.db.MigrationCompatibilityInstrumentedTest": [
        "registeredMigrationsAreContinuous",
        "version39TriggerFixtureReopensWithoutLosingData"
    ],
    "stats.data.ReadingStatsPrivacyInstrumentedTest": [
        "privacyChangeDuringTransactionRollsBackAndClearRejectsOldGeneration"
    ]
}
parser = argparse.ArgumentParser()
parser.add_argument("--results", action="store_true")
args = parser.parse_args()
errors = []
for kind, cases in (("test", jvm), ("androidTest", android)):
    for cls, methods in cases.items():
        path = root / f"app/src/{kind}/kotlin" / Path(*(prefix + cls).split(".")).with_suffix(".kt")
        found = set(re.findall(r"@Test\s+fun\s+(\w+)", path.read_text(encoding="utf-8")))
        if not set(methods) <= found:
            errors.append(f"{cls}: missing {sorted(set(methods)-found)}")
expected = {(prefix + cls, method) for cls, methods in jvm.items() for method in methods}
report = {"mode": "executed_jvm" if args.results else "declarations", "jvm_required": len(expected),
          "instrumentation_declared": sum(map(len, android.values())), "instrumentation_executed": False}
if args.results:
    outcomes = {}
    for path in (root / "app/build/test-results/testGithubDebugUnitTest").glob("TEST-*.xml"):
        for case in ET.parse(path).getroot().iter("testcase"):
            key = (case.get("classname"), case.get("name"))
            if key in expected:
                outcomes.setdefault(key, []).append("not_passed" if any(case.find(tag) is not None for tag in ("failure", "error", "skipped")) else "passed")
    for key in sorted(expected):
        if outcomes.get(key) != ["passed"]:
            errors.append(f"Expected exactly one successful execution: {key}: {outcomes.get(key)}")
    report["jvm_passed"] = sum(outcomes.get(key) == ["passed"] for key in expected)
report["errors"] = errors
report["passed"] = not errors
out = root / "build" / ("rc19-regression-results.json" if args.results else "rc19-regression-audit.json")
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
print(json.dumps(report, indent=2))
raise SystemExit(bool(errors))
