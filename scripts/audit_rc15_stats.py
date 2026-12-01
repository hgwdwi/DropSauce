#!/usr/bin/env python3
"""Validate RC15 resource parity and required test declarations (not test execution)."""
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(__file__).resolve().parents[1]
source = root / "app/src/main/kotlin/org/koitharu/kotatsu"
res = root / "app/src/main/res"
errors = []
keys = set()
for folder in ("stats", "widget/stats"):
    for file in (source / folder).rglob("*.kt"):
        keys.update(re.findall(r"R\.string\.(tsubaki_stats_\w+)", file.read_text(encoding="utf-8")))
if not keys:
    errors.append("No RC15 resource references found")

signatures = {}
for locale in ("values", "values-zh-rCN", "values-ja"):
    strings = {}
    for element in ET.parse(res / locale / "tsubaki_strings.xml").getroot():
        name = element.get("name", "")
        if name.startswith("tsubaki_stats_"):
            if name in strings:
                errors.append(f"{locale}: duplicate {name}")
            strings[name] = "".join(element.itertext())
    if set(strings) != keys:
        errors.append(f"{locale}: missing={sorted(keys-set(strings))}, unused={sorted(set(strings)-keys)}")
    sig = {k: sorted(re.findall(r"%\d+\$[sd]", v)) for k, v in strings.items()}
    if locale == "values":
        signatures = sig
    elif sig != signatures:
        errors.append(f"{locale}: format placeholder mismatch")

test_root = root / "app/src/test/kotlin/org/koitharu/kotatsu/stats"
android_root = root / "app/src/androidTest/kotlin/org/koitharu/kotatsu/stats"
expected = {
    test_root / "domain/ReadingCalendarTest.kt": 6,
    test_root / "domain/ReadingCalendarAccumulatorTest.kt": 3,
    test_root / "domain/OnlineReadingTimerTest.kt": 4,
    test_root / "data/NativeStatsWriteGateTest.kt": 2,
    android_root / "data/ReadingStatsPrivacyInstrumentedTest.kt": 2,
}
counts = {}
for path, minimum in expected.items():
    count = len(re.findall(r"@Test\b", path.read_text(encoding="utf-8"))) if path.exists() else 0
    counts[str(path.relative_to(root))] = count
    if count < minimum:
        errors.append(f"{path.name}: expected at least {minimum} declarations, got {count}")

report = {"passed": not errors, "resources": sorted(keys), "test_declarations": counts, "errors": errors}
output = root / "build/rc15-stats-audit.json"
output.parent.mkdir(parents=True, exist_ok=True)
output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print(json.dumps(report, ensure_ascii=False, indent=2))
raise SystemExit(1 if errors else 0)
