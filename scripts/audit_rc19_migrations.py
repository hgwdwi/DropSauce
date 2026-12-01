#!/usr/bin/env python3
"""Static migration registration audit; not execution of historical migrations."""
import json
import re
from pathlib import Path

root = Path(__file__).resolve().parents[1]
dbdir = root / "app/src/main/kotlin/org/koitharu/kotatsu/core/db"
source = (dbdir / "MangaDatabase.kt").read_text(encoding="utf-8")
errors = []
version = re.search(r"const val DATABASE_VERSION\s*=\s*(\d+)", source)
version = int(version[1]) if version else None
if version != 40:
    errors.append("Unexpected database version")
registration = re.search(r"fun getDatabaseMigrations\([^)]*\).*?=\s*arrayOf\((.*?)\n\)", source, re.S)
pairs = [(int(a), int(b)) for a,b in re.findall(r"Migration(\d+)To(\d+)\s*\(", registration[1] if registration else "")]
expected = [(i, i+1) for i in range(1,40)]
if pairs != expected:
    errors.append("Migration registration chain differs from 1..40")
for a,b in expected:
    path = dbdir / "migrations" / f"Migration{a}To{b}.kt"
    if not path.is_file():
        errors.append(f"Missing migration source {a}->{b}")
if "fallbackToDestructiveMigration" in source:
    errors.append("Destructive fallback present in database source")
schemas = sorted(str(p.relative_to(root)) for p in (root/"app"/"schemas").rglob("*.json") if "MangaDatabase" in str(p))
report = {"version":version,"registered_edges":len(pairs),"expected_edges":len(expected),
          "schema_exports_found":schemas,"historical_upgrade_executed":False,
          "errors":errors,"passed":not errors}
out = root / "build/rc19-migration-audit.json"
out.parent.mkdir(parents=True,exist_ok=True)
out.write_text(json.dumps(report,indent=2)+"\n",encoding="utf-8")
print(json.dumps(report,indent=2))
raise SystemExit(bool(errors))
