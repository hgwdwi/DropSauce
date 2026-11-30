#!/usr/bin/env python3
"""Verify three-language native reader and import resources and actual references."""
import json
import re
import sys
from pathlib import Path
from xml.etree import ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
MAIN = ROOT / "app/src/main"
RES = MAIN / "res"
PREFIX = ("tsubaki_epub_", "tsubaki_comic_", "tsubaki_import_")
FORMAT = re.compile(r"%\d+\$[ds]")
errors = []
locales = {}
for folder in ("values", "values-zh-rCN", "values-ja"):
    strings = {}
    for element in ET.parse(RES / folder / "tsubaki_strings.xml").getroot().findall("string"):
        name = element.attrib["name"]
        if not name.startswith(PREFIX):
            continue
        value = "".join(element.itertext())
        if name in strings or not value.strip():
            errors.append(f"{folder}: duplicate or empty {name}")
        strings[name] = sorted(FORMAT.findall(value))
    locales[folder] = strings

base = locales["values"]
if not base:
    errors.append("No reader/import resources")
for folder, strings in locales.items():
    if strings != base:
        errors.append(f"{folder}: reader/import key or placeholder mismatch")

used = set()
for path in (MAIN / "kotlin").rglob("*.kt"):
    used.update(re.findall(r"R\.string\.(tsubaki_(?:epub|comic|import)_\w+)", path.read_text(encoding="utf-8")))
for path in RES.rglob("*.xml"):
    used.update(re.findall(r"@string/(tsubaki_(?:epub|comic|import)_\w+)", path.read_text(encoding="utf-8")))
for name in sorted(used - base.keys()):
    errors.append(f"Undefined resource: {name}")
for name in sorted(base.keys() - used):
    errors.append(f"Unused resource: {name}")
report = {"counts": {k: len(v) for k, v in locales.items()}, "referenced": len(used),
          "errors": errors, "status": "FAIL" if errors else "PASS"}
out = ROOT / "build/rc13-reader-import-audit.json"
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print(json.dumps(report, ensure_ascii=False, indent=2))
sys.exit(bool(errors))
