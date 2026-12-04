#!/usr/bin/env python3
"""Compare two private production preflight reports without reading source rules."""
import argparse
import json
import re
from collections import Counter
from pathlib import Path

MAX_BYTES = 8 * 1024 * 1024
TOKEN = re.compile(r"^[A-Za-z0-9_.]{1,128}$")
DIGEST = re.compile(r"^[a-f0-9]{64}$")


def read_report(path):
    with Path(path).open("rb") as stream:
        raw = stream.read(MAX_BYTES + 1)
    if len(raw) > MAX_BYTES:
        raise ValueError("Report exceeds size limit")
    report = json.loads(raw)
    if (report.get("schemaVersion") != 2
            or report.get("auditKind") != "PRODUCTION_PREFLIGHT_STATIC_ONLY"
            or report.get("productionParserExecuted") is not True
            or report.get("liveReadingVerified") is not False
            or type(report.get("networkRequests")) is not int
            or report["networkRequests"] != 0):
        raise ValueError("Not a production static-preflight report")
    if not isinstance(report.get("inputSha256"), str) or not DIGEST.fullmatch(report["inputSha256"]):
        raise ValueError("Invalid input digest")
    size = report.get("inputBytes")
    if type(size) is not int or not 1 <= size <= 4 * 1024 * 1024:
        raise ValueError("Invalid source export length")
    rows = report.get("entries")
    if not isinstance(rows, list) or not 1 <= len(rows) <= 2000:
        raise ValueError("Invalid entries")
    counts = Counter()
    for i, row in enumerate(rows, 1):
        if type(row.get("index")) is not int or row["index"] != i:
            raise ValueError("Invalid entry sequence")
        for key in ("enabled", "staticCompatible"):
            if type(row.get(key)) is not bool:
                raise ValueError("Invalid entry flags")
        for key in ("issues", "blockedStages", "inactiveFeatures"):
            values = row.get(key)
            if not isinstance(values, list) or not all(isinstance(v, str) and TOKEN.fullmatch(v) for v in values):
                raise ValueError("Invalid diagnostic code")
        if row["staticCompatible"] != (not row["issues"]):
            raise ValueError("Inconsistent entry issues")
        counts["enabled"] += row["enabled"]
        counts["staticCompatible"] += row["staticCompatible"]
        counts["enabledStaticCompatible"] += row["enabled"] and row["staticCompatible"]
    counts["total"] = len(rows)
    counts["disabled"] = len(rows) - counts["enabled"]
    counts["blocked"] = len(rows) - counts["staticCompatible"]
    counts["enabledBlocked"] = counts["enabled"] - counts["enabledStaticCompatible"]
    for k, v in counts.items():
        if type(report.get(k)) is not int or report[k] != v:
            raise ValueError("Inconsistent report counts")
    return report


def compare(before, after):
    if any(before[k] != after[k] for k in ("inputSha256", "inputBytes", "total", "enabled")):
        raise ValueError("Reports must describe the identical private source export")
    gained, regressed, changed = [], [], []
    for a, b in zip(before["entries"], after["entries"]):
        if a["enabled"] != b["enabled"]:
            raise ValueError("Source enabled state differs")
        idx = a["index"]
        if not a["staticCompatible"] and b["staticCompatible"]:
            gained.append(idx)
        if a["staticCompatible"] and not b["staticCompatible"]:
            regressed.append(idx)
        if set(a["issues"]) != set(b["issues"]):
            changed.append(idx)
    return {
        "schemaVersion": 1,
        "comparisonKind": "PRODUCTION_PREFLIGHT_DELTA",
        "inputSha256": before["inputSha256"],
        "total": before["total"],
        "beforeStaticCompatible": before["staticCompatible"],
        "afterStaticCompatible": after["staticCompatible"],
        "beforeEnabledStaticCompatible": before["enabledStaticCompatible"],
        "afterEnabledStaticCompatible": after["enabledStaticCompatible"],
        "gainedOrdinals": gained,
        "regressedOrdinals": regressed,
        "changedDiagnosticOrdinals": changed,
        "liveReadingVerified": False,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("before")
    parser.add_argument("after")
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    try:
        result = compare(read_report(args.before), read_report(args.after))
        with Path(args.output).open("x", encoding="utf-8") as stream:
            json.dump(result, stream, ensure_ascii=True, indent=2)
            stream.write("\n")
    except (OSError, ValueError, TypeError, AttributeError, KeyError) as exc:
        parser.exit(2, "Comparison rejected: invalid report, mismatched input, or output unavailable.\n")
    print("PRODUCTION_PREFLIGHT_COMPARISON=PASS")
    print("STATIC_COMPATIBLE_DELTA=" + str(result["afterStaticCompatible"] - result["beforeStaticCompatible"]))
    print("LIVE_READING_VERIFIED=FALSE")


if __name__ == "__main__":
    main()
