#!/usr/bin/env python3
"""Fail closed on mismatched online-reader strings and their Kotlin references."""
import json
import re
import sys
from pathlib import Path
from xml.etree import ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "app/src/main/res"
SRC = ROOT / "app/src/main/kotlin/org/koitharu/kotatsu/legado"
PREFIX = "tsubaki_online_"
FORMAT = re.compile(r"%\d+\$[ds]")
errors = []
locales = {}
for folder in ("values", "values-zh-rCN", "values-ja"):
    strings = {}
    for element in ET.parse(RES / folder / "tsubaki_strings.xml").getroot().findall("string"):
        name = element.attrib["name"]
        if not name.startswith(PREFIX):
            continue
        if name in strings:
            errors.append(f"{folder}: duplicate {name}")
        value = "".join(element.itertext())
        if not value.strip():
            errors.append(f"{folder}: empty {name}")
        strings[name] = sorted(FORMAT.findall(value))
    locales[folder] = strings
base = locales["values"]
if not base:
    errors.append("No online reader resources found")
for folder, strings in locales.items():
    for name in sorted(base.keys() - strings.keys()):
        errors.append(f"{folder}: missing {name}")
    for name in sorted(strings.keys() - base.keys()):
        errors.append(f"{folder}: extra {name}")
    for name in sorted(base.keys() & strings.keys()):
        if base[name] != strings[name]:
            errors.append(f"{folder}: format mismatch {name}")
used = set()
for path in SRC.glob("*.kt"):
    used.update(re.findall(r"R\.string\.(tsubaki_online_\w+)", path.read_text(encoding="utf-8")))
for name in sorted(used - base.keys()):
    errors.append(f"Undefined Kotlin resource: {name}")
for name in sorted(base.keys() - used):
    errors.append(f"Unused reader resource: {name}")
report = {"counts": {k: len(v) for k, v in locales.items()},
          "referenced": len(used), "errors": errors, "status": "FAIL" if errors else "PASS"}
out = ROOT / "build/rc5-reader-audit.json"
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print(json.dumps(report, ensure_ascii=False, indent=2))
sys.exit(bool(errors))
