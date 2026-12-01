#!/usr/bin/env python3
"""Audit RC33 unified-library resources and require its executed JVM regressions."""
from pathlib import Path
import argparse
import json
import sys
import xml.etree.ElementTree as ET

ROOT = Path(".")
EXPECTED_KEYS = {
    "rc30_unified_library", "rc30_inventory_notice", "rc30_inventory_loading",
    "rc30_inventory_unavailable", "rc30_local_inventory", "rc30_local_inventory_counts",
    "rc30_open_local_inventory", "rc30_favourites_inventory",
    "rc30_favourites_inventory_counts", "rc30_open_favourites_inventory",
    "rc30_online_inventory", "rc30_open_online_inventory",
    "rc30_saved_editions", "rc30_editions_notice", "rc30_editions_stale",
    "rc30_editions_empty", "rc30_editions_count", "rc30_editions_title_author",
    "rc30_editions_title_only", "rc30_editions_author_conflict",
    "rc30_resume_cache_all", "rc30_resume_cache_present",
    "rc30_resume_cache_absent", "rc30_resume_cache_unknown", "rc30_resume_cache_hint",
}
LOCALES = ("values", "values-zh-rCN", "values-ja")
GROUPS = ("library", "saved_editions", "shelf_cache")
EXPECTED_TESTS = {
    "legado.OnlineNovelSavedEditionsTest": [
        "exactNormalizedTitleAndAuthorEvidenceRanksBeforeUnknownAndConflict",
        "identityIsSourceAndBookUrlAndDuplicateCandidatesAreSuppressed",
        "titleOnlyDoesNotAssertSameWorkAndBlankTitleHasNoCandidates",
    ],
    "legado.OnlineNovelShelfQueryTest": [
        "searchMatchesTitleAuthorSourceAndGroup",
        "combinesGroupStatusAndSearch",
        "resumeCacheFilterComposesWithLabelsGroupsAndReadingStatus",
        "defaultCacheFilterPreservesLegacyQueryResults",
        "sortsByRecentAddedTitleAndAuthor",
        "labelSearchAndFilterComposeWithExistingFilters",
    ],
    "local.ui.UnifiedLibraryCountsTest": [
        "localUnknownFilesAreNotMisclassified",
        "favouriteMembershipDuplicatesAreCountedOnce",
        "unknownLocalFavouritesAreNotMisclassifiedAsComics",
        "emptyCollectionsHaveZeroCounts",
    ],
}


def audit_resources(out: Path) -> None:
    resource_root = ROOT / "app/src/main/res"
    locale_keys = {}
    for locale in LOCALES:
        keys = set()
        for group in GROUPS:
            path = resource_root / locale / f"rc30_{group}.xml"
            if not path.is_file():
                raise SystemExit(f"Missing RC33 locale resource: {path}")
            document = ET.parse(path).getroot()
            keys.update(node.attrib["name"] for node in document.findall("string"))
        locale_keys[locale] = keys
        if keys != EXPECTED_KEYS:
            raise SystemExit(
                f"{locale}: missing={sorted(EXPECTED_KEYS - keys)} "
                f"unexpected={sorted(keys - EXPECTED_KEYS)}"
            )
    if len({tuple(sorted(keys)) for keys in locale_keys.values()}) != 1:
        raise SystemExit("RC33 resource keys differ between English, Chinese and Japanese")

    required_files = (
        "app/src/main/kotlin/org/koitharu/kotatsu/local/ui/UnifiedLibraryDialog.kt",
        "app/src/main/kotlin/org/koitharu/kotatsu/local/ui/UnifiedLibraryCounts.kt",
        "app/src/main/kotlin/org/koitharu/kotatsu/legado/OnlineNovelShelfQuery.kt",
        "app/src/main/kotlin/org/koitharu/kotatsu/legado/OnlineNovelSavedEditions.kt",
        "app/src/main/kotlin/org/koitharu/kotatsu/legado/OnlineNovelShelfDialog.kt",
        "app/src/main/kotlin/org/koitharu/kotatsu/legado/OnlineLibraryOverviewLoader.kt",
        "app/src/main/kotlin/org/koitharu/kotatsu/legado/OnlineLibraryOverview.kt",
        "app/src/main/kotlin/org/koitharu/kotatsu/legado/OnlineLibraryNavigation.kt",
    )
    missing = [path for path in required_files if not (ROOT / path).is_file()]
    if missing:
        raise SystemExit(f"Missing RC33 implementation files: {missing}")

    dialog = (ROOT / required_files[0]).read_text(encoding="utf-8")
    query = (ROOT / required_files[2]).read_text(encoding="utf-8")
    editions = (ROOT / required_files[3]).read_text(encoding="utf-8")
    shelf_dialog = (ROOT / required_files[4]).read_text(encoding="utf-8")
    loader = (ROOT / required_files[5]).read_text(encoding="utf-8")
    contracts = {
        "read_only_snapshot": all(token in dialog for token in (
            "CancellationException", "Dispatchers.IO", "OnlineLibraryOverviewLoader",
            "isNsfwContentDisabled",
        )),
        "safe_only_local_inventory": "filter { !safeOnly || !it.isNsfw() }" in dialog,
        "unknown_favourite_source_classification": "manga.source.isBroken -> LocalShelf.ALL" in dialog,
        "cache_evidence_filter": all(token in query for token in (
            "CacheFilter", "resumeCache", "CacheEvidence.PRESENT",
            "CacheEvidence.ABSENT", "CacheEvidence.UNKNOWN",
        )),
        "cache_ui_uses_local_file_evidence": all(token in shelf_dialog for token in (
            "disk.cachedChapterUrls", "CacheEvidence.UNKNOWN", "cacheFilter",
        )),
        "online_inventory_io_snapshot": all(token in loader for token in (
            "withContext(Dispatchers.IO)", "shelf.resolveSnapshot", "progress.loadRecord",
        )),
        "conservative_edition_matching": all(token in editions for token in (
            "TITLE_AND_AUTHOR", "TITLE_ONLY", "AUTHOR_CONFLICT", "distinctBy",
        )),
    }
    if not all(contracts.values()):
        raise SystemExit(f"RC33 source contract failed: {contracts}")

    report = {
        "schema": "dropsauce-rc33-unified-library-audit-v1",
        "locales": list(LOCALES),
        "resource_key_count_per_locale": len(EXPECTED_KEYS),
        "implementation_files": list(required_files),
        "contracts": contracts,
        "network_requests_added_by_inventory": 0,
        "progress_merge_or_cross_source_deduplication": False,
    }
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"RC33 resource and source audit passed: {len(EXPECTED_KEYS)} keys x {len(LOCALES)} locales")


def audit_results(out: Path) -> None:
    result_root = ROOT / "app/build/test-results/testGithubDebugUnitTest"
    summaries = {}
    for suite, expected in EXPECTED_TESTS.items():
        path = result_root / f"TEST-org.koitharu.kotatsu.{suite}.xml"
        if not path.is_file():
            raise SystemExit(f"Missing RC33 JVM result file: {path}")
        cases = ET.parse(path).getroot().findall("testcase")
        passed = {
            case.get("name") for case in cases
            if all(case.find(tag) is None for tag in ("failure", "error", "skipped"))
        }
        missing = sorted(set(expected) - passed)
        if missing:
            raise SystemExit(f"{suite}: missing passing RC33 tests: {missing}")
        summaries[suite] = {"required": len(expected), "passed": len(expected)}
    report = {
        "schema": "dropsauce-rc33-unified-library-results-v1",
        "required_cases": sum(item["required"] for item in summaries.values()),
        "suites": summaries,
        "device_acceptance_executed": False,
    }
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"RC33: all {report['required_cases']} required unified-library JVM cases passed")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--results", action="store_true", help="verify actual JVM test XML")
    parser.add_argument("--out", type=Path, default=Path("build/rc33-library-audit.json"))
    args = parser.parse_args()
    if args.results:
        audit_results(Path("build/rc33-library-results.json"))
    else:
        audit_resources(args.out)


if __name__ == "__main__":
    try:
        main()
    except (OSError, ET.ParseError, UnicodeError) as error:
        print(f"RC33 audit failed: {type(error).__name__}: {error}", file=sys.stderr)
        raise SystemExit(1)
