#!/usr/bin/env python3
"""RC27 static and executed JVM checks. No external rule or network input."""
import argparse
import json
import pathlib
import re
import xml.etree.ElementTree as ET

from audit_rc27_source_inventory import inspect

ROOT = pathlib.Path(__file__).resolve().parents[1]
EXPECTED = {
    "org.koitharu.kotatsu.legado.LegadoSourcePreflightTest": {
        "inactiveDiscoveryAndReviewRulesArePreservedButNotExecuted",
        "inactiveDiscoveryDoesNotWaiveRequestLoginOrContentRestrictions",
        "volumePredicateRejectsDynamicAndUrlExtractors",
    },
    "org.koitharu.kotatsu.legado.LegadoCssReaderTest": {
        "staticVolumeMarkersAreNotReadableChapters",
    },
    "org.koitharu.kotatsu.lnreader.LnPluginIdentityTest": {
        "safeIds", "acceptsOfficialIndexShape", "rejectsInvalidOrAmbiguousRows",
    },
    "org.koitharu.kotatsu.settings.sources.catalog.ExternalExtensionRepoRepositoryTest": {
        "validation discovers index_v2 from repo_json when given index_min_json url",
        "validation decompresses gzipped protobuf response",
        "migration refuses insecure or credential bearing pointers",
        "separate extension list refuses insecure pointer",
        "index byte limits apply before and after decompression",
    },
}

def check(condition, message):
    if not condition:
        raise ValueError(message)

def resource_keys(directory):
    path = ROOT / "app/src/main/res" / directory / "rc27_sources.xml"
    entries = ET.parse(path).getroot().findall("string")
    keys = {e.attrib["name"]: sorted(re.findall(r"%\d+\$[ds]", "".join(e.itertext()))) for e in entries}
    check(len(keys) == len(entries), "Duplicate RC27 resources")
    return keys

def static():
    keys = resource_keys("values")
    check(len(keys) == 10, "Unexpected RC27 resource count")
    for locale in ("values-zh-rCN", "values-ja"):
        check(keys == resource_keys(locale), "RC27 resource mismatch: " + locale)
    fixture = {"bookSourceName": "Fixture", "bookSourceUrl": "https://example.com",
               "exploreUrl": "@js:neverExecuted()", "ruleSearch": {"bookList": "a", "name": "b", "bookUrl": "c"},
               "ruleToc": {"chapterList": "a", "chapterName": "b", "chapterUrl": "c"},
               "ruleContent": {"content": "text"}}
    result = inspect(json.dumps([fixture, fixture]).encode())
    check(result["entries"] == 2 and result["duplicate_url_entries"] == 1, "Audit duplicate detection")
    check(result["entries_with_preflight_fields"] == 2 and result["entries_with_js_markers"] == 2,
          "Audit feature counting")
    check(result["entries_missing_required_rules"] == 0 and result["network_requests"] == 0,
          "Audit fixture rules")
    check(not result["full_android_preflight_executed"], "Audit must not claim runtime execution")
    return {"resource_keys": len(keys), "locales": 3, "inventory_fixture": "PASS", "runtime_tests": "NOT_CHECKED"}

def executed():
    base = ROOT / "app/build/test-results/testGithubDebugUnitTest"
    results = {}
    for classname, methods in EXPECTED.items():
        xml = base / ("TEST-" + classname + ".xml")
        cases = ET.parse(xml).getroot().findall("testcase")
        passed = {c.attrib.get("name", "") for c in cases
                  if all(c.find(tag) is None for tag in ("failure", "error", "skipped"))}
        missing = methods - passed
        check(not missing, classname + " missing passing cases: " + ", ".join(sorted(missing)))
        results[classname] = sorted(methods)
    return {"executed_passing_cases": sum(map(len, results.values())), "cases": results,
            "device_tests_executed": False}

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--results", action="store_true")
    args = parser.parse_args()
    result = executed() if args.results else static()
    output = ROOT / "build" / ("rc27-integration-results.json" if args.results else "rc27-integration-audit.json")
    output.parent.mkdir(exist_ok=True)
    output.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(result, indent=2))
