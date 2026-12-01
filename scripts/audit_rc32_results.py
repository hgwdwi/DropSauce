#!/usr/bin/env python3
"""Require successful execution of the 13 actual RC32 JVM regression cases."""
from pathlib import Path
import xml.etree.ElementTree as ET

root = Path("app/build/test-results/testGithubDebugUnitTest")
expected = {
    "explore.domain.DiscoveryCategoryTest": ["unsupportedCategoryDoesNotSubstituteUnrelatedOrder", "latestPrefersUpdatedAndAcceptsNewest", "supportedCategoryRetainsItsExactOrder"],
    "explore.domain.DiscoveryGenreTest": ["multilingualAliasesResolveToSameGenre", "unknownAndCompoundLabelsAreNotGuessed", "multipleGenresPreserveIndependentMembership"],
    "suggestions.domain.RecommendationExplanationTest": ["matchingInterestsAreLimitedAndDeduplicated", "missingEvidenceProducesNoExplanation"],
    "suggestions.domain.RecommendationRankingTest": ["excludesSeedsAndKeepsHighestScoringDuplicate", "quotaPrefersDiversityButFillsAvailableSlots", "repeatedPreferenceMatchesCannotInflateRelevance"],
    "tracker.ui.updates.UpdatesDisplayFilterTest": ["typesRemainIndependent", "mostNewSortIsStable"],
}
for suite, cases in expected.items():
    path = root / f"TEST-org.koitharu.kotatsu.{suite}.xml"
    tests = ET.parse(path).getroot().findall("testcase")
    passed = {t.get("name") for t in tests if all(t.find(k) is None for k in ("failure", "error", "skipped"))}
    missing = set(cases) - passed
    if missing:
        raise SystemExit(f"{suite}: missing passing tests: {sorted(missing)}")
print("RC32: all 13 required JVM cases passed; device acceptance not executed")
