#!/usr/bin/env python3
"""Validate RC19 acceptance plan and report blockers. Never turns missing evidence into PASS."""
import argparse
import collections
import json
import re
from pathlib import Path

root = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--matrix", type=Path, default=root / "qa/rc19_acceptance_matrix.json")
parser.add_argument("--candidate", help="Exact commit for a completed acceptance report")
parser.add_argument("--require-p0", action="store_true")
args = parser.parse_args()
data = json.loads(args.matrix.read_text(encoding="utf-8"))
errors = []
if data.get("schema") != 1:
    errors.append("Unsupported matrix schema")
if not re.fullmatch("[0-9a-f]{40}", data.get("base_commit", "")):
    errors.append("Invalid base commit")
if args.require_p0 and not args.candidate:
    errors.append("Exact candidate required for P0 gate")
if args.candidate and not re.fullmatch("[0-9a-f]{40}", args.candidate):
    errors.append("Invalid candidate")
cases = data["cases"]
ids = collections.Counter(c["id"] for c in cases)
if any(v != 1 for v in ids.values()):
    errors.append("Duplicate case IDs")
if len(cases) < 40:
    errors.append("Missing baseline cases")
if set(c["phase"] for c in cases) != set("BCDEF"):
    errors.append("Incomplete phase coverage")
blocked = []
for c in cases:
    if c["priority"] not in ("P0", "P1") or c["method"] not in ("device", "instrumentation", "static", "manual", "jvm", "ci"):
        errors.append("Invalid classification: " + c["id"])
    if c["status"] not in ("NOT_RUN", "PASS", "FAIL", "BLOCKED"):
        errors.append("Invalid status: " + c["id"])
    if c["status"] == "PASS":
        evidence = c["evidence"]
        if not args.candidate or not evidence or not all(
            isinstance(e, dict) and e.get("commit") == args.candidate and
            e.get("method") == c["method"] and str(e.get("reference", "")).strip()
            for e in evidence
        ):
            errors.append("Missing exact-candidate evidence: " + c["id"])
    if c["priority"] == "P0" and c["status"] != "PASS":
        blocked.append(c["id"])
report = {"schema_valid": not errors, "cases": len(cases), "by_status": dict(collections.Counter(c["status"] for c in cases)),
          "p0_blockers": blocked, "errors": errors, "release_ready_by_matrix": not errors and not blocked}
out = root / "build/rc19-acceptance-audit.json"
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print(json.dumps(report, ensure_ascii=False, indent=2))
raise SystemExit(bool(errors or (args.require_p0 and blocked)))
