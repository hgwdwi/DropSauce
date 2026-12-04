import json
import tempfile
import unittest
from pathlib import Path

from compare_production_preflight import read_report, compare


def fixture(flags, digest="a" * 64):
    rows = [{"index": i, "enabled": True, "staticCompatible": flag,
             "issues": [] if flag else ["TOP_LEVEL.loginUrl"],
             "blockedStages": [] if flag else ["TOP_LEVEL"],
             "inactiveFeatures": []}
            for i, flag in enumerate(flags, 1)]
    n = sum(flags)
    return {"schemaVersion": 2, "auditKind": "PRODUCTION_PREFLIGHT_STATIC_ONLY",
            "productionParserExecuted": True, "inputSha256": digest,
            "inputBytes": 100, "total": len(rows), "enabled": len(rows),
            "disabled": 0, "staticCompatible": n, "enabledStaticCompatible": n,
            "blocked": len(rows) - n, "enabledBlocked": len(rows) - n,
            "liveReadingVerified": False, "networkRequests": 0, "entries": rows}


class ComparisonTest(unittest.TestCase):
    def load(self, report):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "report.json"
            path.write_text(json.dumps(report), encoding="utf-8")
            return read_report(path)

    def test_gain_and_regression(self):
        result = compare(self.load(fixture([False, True, True])),
                         self.load(fixture([True, False, True])))
        self.assertEqual([1], result["gainedOrdinals"])
        self.assertEqual([2], result["regressedOrdinals"])
        self.assertEqual([1, 2], result["changedDiagnosticOrdinals"])
        self.assertFalse(result["liveReadingVerified"])

    def test_reject_mismatched_input(self):
        with self.assertRaises(ValueError):
            compare(self.load(fixture([True])),
                    self.load(fixture([True], "b" * 64)))

    def test_reject_structural_projection(self):
        report = fixture([True])
        report["productionParserExecuted"] = False
        with self.assertRaises(ValueError):
            self.load(report)

    def test_reject_inconsistent_counts_and_duplicate_indices(self):
        report = fixture([True, False])
        report["blocked"] = 0
        with self.assertRaises(ValueError):
            self.load(report)
        report = fixture([True, False])
        report["entries"][1]["index"] = 1
        with self.assertRaises(ValueError):
            self.load(report)

    def test_reject_raw_diagnostics(self):
        report = fixture([False])
        report["entries"][0]["issues"] = ["https://private.example/login?token=secret"]
        with self.assertRaises(ValueError):
            self.load(report)


if __name__ == "__main__":
    unittest.main()
