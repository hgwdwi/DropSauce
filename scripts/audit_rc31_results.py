#!/usr/bin/env python3
"""Require successful execution of the exact RC31 regression cases."""
from pathlib import Path
import xml.etree.ElementTree as ET

root = Path("app/build/test-results/testGithubDebugUnitTest")
expected = {
    "download.domain.DownloadProgressScaleTest": ["variablePagesDoNotReverseProgress", "invalidAndExtremeInputsRemainBounded", "chapterBoundaryIsStable"],
    "download.ui.list.DownloadQueueFilterTest": ["everyStateHasExactlyOneSpecificFilter", "pausedTasksAreNotActiveDownloads"],
    "legado.OnlineNovelCacheRetryTest": ["missingIncludesFailedAndUnprocessedChapters", "evictedChapterRemainsMissingDespiteSuccessfulWrite"],
    "download.domain.DownloadChapterIntegrityTest": ["requiresAllExpectedPages", "invalidOrEmptyCountsAreNotComplete"],
    "settings.userdata.storage.StorageUsageMathTest": ["cacheBreakdownDoesNotDoubleCount", "invalidTotalsAndFractionsStayBounded"],
}
for suite, cases in expected.items():
    path = root / f"TEST-org.koitharu.kotatsu.{suite}.xml"
    tests = ET.parse(path).getroot().findall("testcase")
    passed = {t.get("name") for t in tests if all(t.find(k) is None for k in ("failure", "error", "skipped"))}
    missing = set(cases) - passed
    if missing:
        raise SystemExit(f"{suite}: missing passing tests: {sorted(missing)}")
print("RC31: all 11 required JVM cases passed; device acceptance not executed")
