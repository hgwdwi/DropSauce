#!/usr/bin/env python3
"""Require successful execution, not merely declaration, of RC30 tests."""
from pathlib import Path
import xml.etree.ElementTree as ET

root = Path("app/build/test-results/testGithubDebugUnitTest")
expected = {
    "UnifiedSearchIdentityTest": [
        "engineNamespacesDoNotCollide", "mihonPackageAndSourceIdBothMatter",
        "configuredLegadoUrlsRemainDistinct", "nativeWorkIdsAreScopedToSources",
        "blankNativeIdIsRejected",
    ],
    "UnifiedWorkMatcherTest": [
        "normalizedMetadataMatches", "differentMetadataDoesNotMatch",
        "unknownMetadataStaysSeparate", "groupsPreserveOrderAndEveryVersion",
    ],
    "SearchSourceHealthTest": [
        "emptyIsSuccessAndCancellationIsIgnored", "repeatedFailuresAndRecovery",
        "rollingWindowAndIsolation", "sourceLimitAndClear",
    ],
}
for suite, cases in expected.items():
    path = root / f"TEST-org.koitharu.kotatsu.search.domain.{suite}.xml"
    tests = ET.parse(path).getroot().findall("testcase")
    passed = {t.get("name") for t in tests if all(t.find(k) is None for k in ("failure", "error", "skipped"))}
    missing = set(cases) - passed
    if missing:
        raise SystemExit(f"{suite}: missing passing tests: {sorted(missing)}")
print("RC30: all 13 required JVM cases passed; device acceptance not executed")
