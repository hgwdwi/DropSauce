#!/usr/bin/env python3
"""Offline checks for final-attempt reader evidence; no Android device required."""
from __future__ import annotations

import copy
from pathlib import Path
import tempfile
import unittest
import xml.etree.ElementTree as ET

import reader_acceptance_evidence as evidence

LONG_LINE = ("MANGA_READER_PERF device=Emulator Model api=36 pages=100 firstPaintMs=124 "
             "coldP50Ms=3250 coldP95Ms=6483 warmP50Ms=3214 warmP95Ms=6383 "
             "peakReservedUnits=3 maxReservedUnits=32 peakNativePssKb=14213 peakTotalPssKb=235762 "
             "requestsAfterCold=100 requestsAfterWarm=100 composedImages=1")
FLICK_LINE = ("MANGA_READER_FLICK_PERF device=Emulator Model api=36 pages=120 flicks=10 reachedPage=17 "
              "gestureDispatchMs=511 settleMs=441 requests=18 warmRevisitRequests=19 "
              "warmRevisitPageRequestsBefore=1 warmRevisitPageRequestsAfter=1 "
              "peakReservedUnits=2 maxReservedUnits=32 peakNativePssKb=13761 peakTotalPssKb=222405 composedImages=2")
BOUNDARY_LINE = ("MANGA_READER_BOUNDARY_PERF device=Emulator Model api=36 pages=12 warmRequestStartedMs=250 "
                 "cacheReadMs=54 targetPageRequestsBefore=1 targetPageRequestsAfter=1 nextChapterLoads=1 "
                 "thirdChapterLoads=0 nextChapterProgressEvents=0 nextChapterTransitions=0")
LINES = {evidence.LONG: LONG_LINE, evidence.FLICK: FLICK_LINE, evidence.BOUNDARY: BOUNDARY_LINE}


class EvidenceTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.suite = Path(self.temp.name)
        self.reports = self.suite / "reports"
        self.reports.mkdir()
        self.xml({name: True for name in evidence.CASE_NAMES.values()})
        for marker, line in LINES.items():
            self.log(marker, line + "\n" + line + "\n")

    def xml(self, results: dict[str, bool], name="TEST-device.xml"):
        root = ET.Element("testsuite")
        for case, passed in results.items():
            node = ET.SubElement(root, "testcase", classname=evidence.READER_CLASS, name=case)
            if not passed:
                ET.SubElement(node, "failure").text = "fixture failure"
        ET.ElementTree(root).write(self.reports / name, encoding="utf-8")

    def log(self, marker, line):
        path = self.reports / ("logcat-" + evidence.READER_CLASS + "-" + evidence.CASE_NAMES[marker] + ".txt")
        path.write_text(line, encoding="utf-8")
        return path

    def extract(self, count=3):
        return evidence.extract(self.suite, count, True, True)

    def test_per_test_logcat_and_duplicate_lines_are_valid(self):
        result = self.extract()
        self.assertEqual("PASS_READER_SUITE_AND_BENCHMARKS", result["status"])
        self.assertEqual("Emulator Model", result["benchmarks"][evidence.LONG]["metrics"]["device"])
        self.assertEqual(3, result["distinct_test_count"])
        # Another speculative request may complete during the exact page's cache revisit.
        self.assertEqual(19, result["benchmarks"][evidence.FLICK]["metrics"]["warmRevisitRequests"])

    def test_unrelated_test_failure_keeps_metrics_but_not_pass_status(self):
        results = {name: True for name in evidence.CASE_NAMES.values()}
        results["otherReaderTest"] = False
        self.xml(results)
        result = self.extract(4)
        self.assertEqual("DIAGNOSTIC_ONLY", result["status"])
        self.assertFalse(result["suite_passed"])
        self.assertTrue(result["benchmarks_passed"])
        self.assertTrue(result["benchmarks"][evidence.FLICK]["passed"])

    def test_missing_or_failed_corresponding_xml_rejects_marker(self):
        self.xml({evidence.CASE_NAMES[evidence.LONG]: True,
                  evidence.CASE_NAMES[evidence.FLICK]: False})
        result = self.extract()
        self.assertFalse(result["benchmarks_passed"])
        self.assertFalse(result["benchmarks"][evidence.FLICK]["passed"])
        self.assertFalse(result["benchmarks"][evidence.BOUNDARY]["passed"])

    def test_conflicting_records_are_rejected(self):
        self.log(evidence.FLICK, FLICK_LINE + "\n" + FLICK_LINE.replace("reachedPage=17", "reachedPage=21"))
        self.assertFalse(self.extract()["benchmarks"][evidence.FLICK]["passed"])

    def test_invalid_metrics_and_page_cache_refetch_are_rejected(self):
        self.log(evidence.FLICK, FLICK_LINE.replace("warmRevisitPageRequestsAfter=1", "warmRevisitPageRequestsAfter=2"))
        self.log(evidence.LONG, LONG_LINE.replace("peakReservedUnits=3", "peakReservedUnits=33"))
        self.log(evidence.BOUNDARY, BOUNDARY_LINE.replace("nextChapterTransitions=0", "nextChapterTransitions=1"))
        result = self.extract()
        self.assertFalse(any(item["passed"] for item in result["benchmarks"].values()))

    def test_retry_does_not_resurrect_stale_first_attempt(self):
        self.log(evidence.FLICK, "").unlink()
        (self.suite / "gradle.log").write_text(FLICK_LINE)
        (self.suite / "gradle-retry.log").write_text("no evidence in retry")
        (self.suite / "reports-attempt1").mkdir()
        (self.suite / "reports-attempt1" / ("logcat-" + evidence.CASE_NAMES[evidence.FLICK] + ".txt")).write_text(FLICK_LINE)
        self.assertFalse(self.extract()["benchmarks"][evidence.FLICK]["passed"])

    def test_duplicate_xml_does_not_inflate_coverage(self):
        self.xml({name: True for name in evidence.CASE_NAMES.values()}, "TEST-copy.xml")
        result = self.extract(4)
        self.assertEqual(3, result["distinct_test_count"])
        self.assertFalse(result["suite_passed"])

    def test_legacy_flick_record_diagnostic_without_required_exact_target_counts(self):
        self.log(evidence.FLICK, FLICK_LINE.replace(
            " warmRevisitPageRequestsBefore=1 warmRevisitPageRequestsAfter=1", ""))
        self.assertFalse(self.extract()["benchmarks"][evidence.FLICK]["passed"])
        legacy = evidence.extract(self.suite, 3, False, False)
        self.assertTrue(legacy["benchmarks"][evidence.FLICK]["passed"])

    def test_same_device_comparison_and_diagnostic_only_for_failed_suite(self):
        baseline = self.extract()
        candidate = copy.deepcopy(baseline)
        candidate["benchmarks"][evidence.LONG]["metrics"]["firstPaintMs"] = 100
        result = evidence.compare(baseline, candidate)
        self.assertEqual("COMPARABLE_SINGLE_RUNS", result["status"])
        self.assertEqual(-24, result["comparisons"][evidence.LONG]["metrics"]["firstPaintMs"]["delta"])
        candidate["status"] = "DIAGNOSTIC_ONLY"
        self.assertEqual("DIAGNOSTIC_ONLY", evidence.compare(baseline, candidate)["status"])
        candidate = copy.deepcopy(baseline)
        candidate["benchmarks"][evidence.FLICK]["metrics"]["api"] = 35
        result = evidence.compare(baseline, candidate)
        self.assertEqual("DIAGNOSTIC_ONLY", result["status"])
        self.assertFalse(result["comparisons"][evidence.FLICK]["comparable"])


if __name__ == "__main__":
    unittest.main()
