#!/usr/bin/env python3
"""RC17 static UI resource, binding and regression declaration gate."""
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(__file__).resolve().parents[1]
main = root / "app/src/main"
res = main / "res"
errors = []
prefix = r"tsubaki_ui_\w+"
refs = set()
dims = set()
for path in (main / "kotlin").rglob("*.kt"):
    source = path.read_text(encoding="utf-8")
    refs.update(re.findall(r"R\.string\.(" + prefix + r")", source))
    dims.update(re.findall(r"R\.dimen\.(library_\w+)", source))
for path in res.rglob("*.xml"):
    source = path.read_text(encoding="utf-8")
    refs.update(re.findall(r"@string/(" + prefix + r")", source))
    dims.update(re.findall(r"@dimen/(library_\w+)", source))
expected = {"tsubaki_ui_" + key for key in (
    "shelf_tools", "preview_paragraph", "calendar_list", "previous_day", "choose_day", "next_day")}
if not expected <= refs:
    errors.append(f"Missing required UI references: {sorted(expected - refs)}")
baseline = None
resources = {}
for locale in ("values", "values-zh-rCN", "values-ja"):
    values = {}
    for item in ET.parse(res / locale / "tsubaki_strings.xml").getroot():
        key = item.get("name", "")
        if re.fullmatch(prefix, key):
            value = "".join(item.itertext())
            if key in values or not value.strip():
                errors.append(f"{locale}: duplicate/empty {key}")
            values[key] = sorted(re.findall(r"%\d+\$[sd]", value))
    if set(values) != refs:
        errors.append(f"{locale}: missing={sorted(refs-values.keys())}, unused={sorted(values.keys()-refs)}")
    if baseline is None:
        baseline = values
    elif baseline != values:
        errors.append(f"{locale}: placeholder mismatch")
    resources[locale] = len(values)
defined = {item.get("name"): (item.text or "").strip()
           for item in ET.parse(res / "values/dimens.xml").getroot()
           if item.tag == "dimen" and (item.get("name") or "").startswith("library_")}
required_dims = {"library_" + key for key in ("space_compact", "space_related", "space_card", "space_section", "touch_min")}
if not required_dims <= dims or not dims <= defined.keys():
    errors.append("Shared library dimension references incomplete")
if defined.get("library_touch_min") != "48dp":
    errors.append("Shared touch target changed")
layout = ET.parse(res / "layout/view_local_shelf_selector.xml").getroot()
ids = {x.attrib.get("{http://schemas.android.com/apk/res/android}id", "").removeprefix("@+id/") for x in layout.iter()}
ids.discard("")
required_ids = {"localCollectionHeading", "onlineRecent", "onlineSummary", "openOnlineShelf",
                "openOnlineSources", "shelfAll", "shelfComics", "shelfNovels", "shelfToggleGroup"}
if not required_ids <= ids:
    errors.append(f"Missing local shelf bindings: {sorted(required_ids - ids)}")
test_root = root / "app/src/test/kotlin/org/koitharu/kotatsu"
tests = {
    "legado/OnlineReaderColorRolesTest.kt": ["fixedReaderPageColorsRemainStable", "normalTextAndControlRolesMeetContrastThresholds"],
    "stats/ui/CalendarPresentationTest.kt": ["gridRequiresFullSizeTargetsAndOrdinaryFontScale", "availableDatesExcludeFutureDatesAndHandleLeapYears"],
}
for path, names in tests.items():
    source = (test_root / path).read_text(encoding="utf-8")
    found = set(re.findall(r"@Test\s+fun\s+(\w+)", source))
    if not set(names) <= found:
        errors.append(f"{path}: missing {sorted(set(names)-found)}")
report = {"passed": not errors, "resources": resources, "references": sorted(refs),
          "dimensions": defined, "binding_ids": sorted(ids), "required_test_declarations": tests,
          "errors": errors}
out = root / "build/rc17-ui-audit.json"
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print(json.dumps(report, ensure_ascii=False, indent=2))
raise SystemExit(bool(errors))
