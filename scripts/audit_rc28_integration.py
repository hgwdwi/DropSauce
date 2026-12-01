#!/usr/bin/env python3
"""RC28 offline structural checks and executed JUnit result verification."""
import argparse
import json
from pathlib import Path
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
EXPECTED = {
    "org.koitharu.kotatsu.legado.LocalSourceCompatibilityAuditTest": [
        "fixtureReportsCompatibleAndBlockedEntriesSeparately",
    ],
    "org.koitharu.kotatsu.legado.LegadoSourcePreflightTest": [
        "bookUrlPatternIsInertAndDoesNotAuthorizeForeignLinks",
        "bookUrlPatternDoesNotWaiveBlockingFields",
    ],
    "org.koitharu.kotatsu.legado.LegadoCssReaderTest": [
        "staticVolumeMarkersAreNotReadableChapters",
    ],
    "org.koitharu.kotatsu.legado.OnlineNovelDirectoryQueryTest": [
        "volumeSearchPreservesChapterIndicesAndCachedScope",
    ],
    "org.koitharu.kotatsu.legado.OnlineNovelChapterMatchTest": [
        "uniqueTitleNormalizesWithoutRenumbering",
        "repeatedTitlesRequireVolumeEvidence",
        "noOrdinalFallbackOrFabricatedMatch",
    ],
    "org.koitharu.kotatsu.search.ui.GlobalSearchScopeTest": [
        "scope choice on the results screen is persisted",
        "discovery routes explicitly scope search and prefill Legado without running requests",
    ],
}
DEVICE = {
    "org.koitharu.kotatsu.legado.OnlineNovelDiskCacheInstrumentedTest":
        ["directoryVolumeMetadataRoundTripsWithoutRuleVariables"],
    "org.koitharu.kotatsu.lnreader.LnRuntimePayloadInstrumentedTest":
        ["validEmptyListAndValidItemsRemainSupported", "malformedPayloadsAreNotEmptySuccesses"],
}

def require(condition, message):
    if not condition:
        raise ValueError(message)

def keys(locale, file):
    entries = ET.parse(ROOT / "app/src/main/res" / locale / file).getroot().findall("string")
    result = {x.attrib["name"]: sorted(re.findall(r"%\d+\$[ds]", "".join(x.itertext()))) for x in entries}
    require(len(result) == len(entries), "Duplicate resources")
    return result

def static():
    resources = {}
    for file, count in (("rc28_discovery.xml", 5), ("rc28_source_preview.xml", 6)):
        base = keys("values", file)
        require(len(base) == count, "Unexpected resource count " + file)
        for locale in ("values-zh-rCN", "values-ja"):
            require(keys(locale, file) == base, "Locale mismatch " + locale + "/" + file)
        resources[file] = count
    for group, source_set in ((EXPECTED, "test"), (DEVICE, "androidTest")):
        for name, cases in group.items():
            source = ROOT / "app/src" / source_set / "kotlin" / (name.replace(".", "/") + ".kt")
            contents = source.read_text(encoding="utf-8")
            for case in cases:
                require(case in contents, "Missing declared test " + case)
    return {"resources": resources, "locales": 3, "jvm_declared": sum(map(len, EXPECTED.values())),
            "device_declared": sum(map(len, DEVICE.values())), "live_sources_verified": False}

def results():
    root = ROOT / "app/build/test-results/testGithubDebugUnitTest"
    passed = {}
    for name, cases in EXPECTED.items():
        items = ET.parse(root / ("TEST-" + name + ".xml")).getroot().findall("testcase")
        valid = {x.attrib.get("name") for x in items if all(x.find(tag) is None for tag in ("failure", "error", "skipped"))}
        missing = set(cases) - valid
        require(not missing, name + " missing successful cases: " + ", ".join(sorted(missing)))
        passed[name] = cases
    return {"passing_required_jvm_cases": sum(map(len, passed.values())), "cases": passed,
            "device_tests_executed": False, "user_source_pack_tested": False}

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--results", action="store_true")
    args = parser.parse_args()
    result = results() if args.results else static()
    output = ROOT / "build" / ("rc28-integration-results.json" if args.results else "rc28-integration-audit.json")
    output.parent.mkdir(exist_ok=True)
    output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(result, indent=2))
