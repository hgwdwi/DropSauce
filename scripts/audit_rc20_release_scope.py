#!/usr/bin/env python3
"""Check scope coverage, never authorize publication or infer readiness from CI."""
import collections
import json
import re
from pathlib import Path

root = Path(__file__).resolve().parents[1]
scope = json.loads((root / "qa/rc20_release_scope.json").read_text(encoding="utf-8"))
matrix = json.loads((root / "qa/rc19_acceptance_matrix.json").read_text(encoding="utf-8"))
errors = []
if scope.get("schema") != 1:
    errors.append("Unsupported release scope schema")
if not re.fullmatch("[0-9a-f]{40}", scope.get("base_commit", "")):
    errors.append("Invalid base commit")
mapped = collections.Counter(case for group in scope["groups"] for case in group["acceptance_cases"])
expected = collections.Counter(case["id"] for case in matrix["cases"])
if mapped != expected:
    errors.append("Acceptance mapping must include each matrix case exactly once")
if len({g["id"] for g in scope["groups"]}) != len(scope["groups"]):
    errors.append("Duplicate scope group")
gates = scope["release_gates"]
if {g["id"] for g in gates} != {f"G{i:02d}" for i in range(1,8)} or len(gates) != 7:
    errors.append("Missing or duplicate release gate")
if scope.get("release_authorized") is not False:
    errors.append("Planning manifest cannot authorize publication")
if any(g["status"] != "PENDING" for g in gates):
    errors.append("Planning gate status must remain pending; actual evidence is separate")
blockers = [c["id"] for c in matrix["cases"] if c["priority"] == "P0" and c["status"] != "PASS"]
report = {"schema_valid": not errors, "mapped_cases": len(mapped), "groups":len(scope["groups"]),
          "unresolved_p0":blockers,"release_gates_pending":[g["id"] for g in gates],
          "publication_authorized":False,"errors":errors}
out = root / "build/rc20-release-scope-audit.json"
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(json.dumps(report, indent=2)+"\n", encoding="utf-8")
print(json.dumps(report, indent=2))
raise SystemExit(bool(errors))
