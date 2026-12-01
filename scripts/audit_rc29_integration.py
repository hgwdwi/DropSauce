#!/usr/bin/env python3
"""RC29 resource parity and required executed JVM regressions, not device acceptance."""
import argparse
import json
from pathlib import Path
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
EXPECTED = {
    "org.koitharu.kotatsu.legado.OnlineNovelVolumeDirectoryTest": [
        "repeatedVolumeNamesRemainDistinctAndUnlabeledChaptersRemainVisible",
        "searchTemporarilyExpandsMatchesWithoutRenumbering",
        "currentChapterScrollUsesRealIndexOrCollapsedHeader",
        "oldCacheWithoutVolumeRemainsFlat"
    ],
    "org.koitharu.kotatsu.legado.IllustrationViewportTest": [
        "portraitImageCannotPanIntoHorizontalLetterbox",
        "focalZoomPreservesPointWhereBoundsAllow",
        "fitResetAndMaximumScaleClamp",
        "resizedViewportReclampsAndInvalidInputResets"
    ],
    "org.koitharu.kotatsu.reader.ui.pager.webtoon.WebtoonGeometryTest": [
        "longImageDoesNotOverflowBeforeDivision",
        "scrollClampsWithoutOverflow",
        "ordinaryAndUnmeasuredImagesRemainSafe"
    ],
    "org.koitharu.kotatsu.reader.domain.ReaderPreloadBudgetTest": [
        "normalPagedReaderRetainsExistingBatchSizes",
        "webtoonUsesSmallerBackgroundBatches"
    ],
    "org.koitharu.kotatsu.legado.OnlineNovelTextChunksTest": [
        "reconstructsLongUnicodeTextWithoutDroppingWhitespace",
        "neverSplitsSurrogatePairAtBoundary",
        "avoidsForcedBoundaryBeforeClosingPunctuation",
        "avoidsSplittingCombiningMarksAndEmojiJoinersWhenPossible",
        "restorationUsesCharacterOffsetAcrossChangedChunkBoundaries",
        "restorationSelectsContainingChunkAndClampsBounds",
        "emptyAndMinimumChunkSizesAreSafe"
    ],
    "org.koitharu.kotatsu.legado.OnlineNovelTapNavigationTest": [
        "mapsZonesAtActualTextWidth",
        "invalidCoordinatesDoNotNavigate",
        "scrollStepUsesViewportAndNeverReturnsChapterAction"
    ],
    "org.koitharu.kotatsu.legado.OnlineNovelCacheReadPolicyTest": [
        "weakNetworkPrefersValidPlainCacheWithoutChangingNormalUpgradePolicy",
        "explicitOfflineModeUsesPlainCacheAndRejectsMissingOrInvalidText",
        "weakNetworkDisablesSpeculationWithoutOverwritingUserPreference"
    ]
}
RESOURCES = {
    "rc29_volume_directory.xml": 4,
    "rc29_illustration_viewer.xml": 3,
    "rc29_tap_navigation.xml": 1,
    "rc29_weak_network.xml": 2,
}

def require(condition, message):
    if not condition:
        raise ValueError(message)

def keys(locale, file):
    entries = ET.parse(ROOT / "app/src/main/res" / locale / file).getroot().findall("string")
    result = {x.attrib["name"]: sorted(re.findall(r"%(?:\d+\$[ds]|%)", "".join(x.itertext()))) for x in entries}
    require(len(result) == len(entries), "Duplicate resources " + file)
    return result

def static():
    for file, count in RESOURCES.items():
        base = keys("values", file)
        require(len(base) == count, "Unexpected resource count " + file)
        for locale in ("values-zh-rCN", "values-ja"):
            require(keys(locale, file) == base, "Locale mismatch " + locale + "/" + file)
    for name, cases in EXPECTED.items():
        source = ROOT / "app/src/test/kotlin" / (name.replace(".", "/") + ".kt")
        contents = source.read_text(encoding="utf-8")
        for case in cases:
            require(re.search(r"@Test\s+fun\s+" + re.escape(case) + r"\s*\(", contents), "Missing declared test " + case)
    return {"resources": RESOURCES, "locales": 3,
            "required_jvm_cases": sum(map(len, EXPECTED.values())), "device_verified": False}

def results():
    root = ROOT / "app/build/test-results/testGithubDebugUnitTest"
    passed = {}
    for name, cases in EXPECTED.items():
        suite = ET.parse(root / ("TEST-" + name + ".xml")).getroot()
        items = suite.findall("testcase")
        valid = {x.attrib.get("name") for x in items if all(x.find(tag) is None for tag in ("failure", "error", "skipped"))}
        missing = set(cases) - valid
        require(not missing, name + " missing successful cases: " + ", ".join(sorted(missing)))
        passed[name] = cases
    return {"passing_required_jvm_cases": sum(map(len, passed.values())), "cases": passed,
            "device_tests_executed": False, "performance_measured": False}

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--results", action="store_true")
    args = parser.parse_args()
    result = results() if args.results else static()
    output = ROOT / "build" / ("rc29-integration-results.json" if args.results else "rc29-integration-audit.json")
    output.parent.mkdir(exist_ok=True)
    output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(result, indent=2))
