#!/usr/bin/env python3
"""RC16 static resource and test-declaration gate; does not execute tests."""
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(__file__).resolve().parents[1]
app = root / "app/src"
prefix = r"tsubaki_(?:smart|labels|native)_\w+"
package = "kotlin/org/koitharu/kotatsu"
ui = [
    "legado/OnlineNovelShelfDialog.kt",
    "legado/OnlineShelfLabelDialogs.kt",
    "favourites/ui/categories/select/FavoriteDialog.kt",
    "local/ui/LocalListFragment.kt",
]
errors = []
references = set()
for rel in ui:
    references.update(re.findall(r"R\.string\.(" + prefix + r")",
                                 (app / "main" / package / rel).read_text(encoding="utf-8")))
if len(references) < 35:
    errors.append("Expected at least 35 RC16 UI resource references")
resources = {}
baseline = None
for locale in ("values", "values-zh-rCN", "values-ja"):
    path = app / "main/res" / locale / "tsubaki_strings.xml"
    elements = ET.parse(path).getroot()
    values = {}
    for item in elements:
        name = item.get("name", "")
        if name in references:
            if name in values:
                errors.append(f"{locale}: duplicate {name}")
            values[name] = sorted(re.findall(r"%\d+\$[sd]", "".join(item.itertext())))
    missing = sorted(references - values.keys())
    if missing:
        errors.append(f"{locale}: missing {missing}")
    if baseline is None:
        baseline = values
    elif baseline != values:
        errors.append(f"{locale}: inconsistent placeholders")
    resources[locale] = {"count": len(values), "missing": missing}
expected = {
    "test/legado/OnlineSmartShelfTest.kt": [
        "availabilityAndCheckpointAreIndependent", "recentUsesInclusiveSevenCivilDaysAndExcludesFuture",
        "addedAndUngroupedDoNotRequireAvailableSource", "collectionAndExistingQueryComposeWithoutChangingOrder",
        "emptyShelfHasEveryCollectionWithZeroCount"],
    "test/legado/OnlineNovelShelfStoreTest.kt": [
        "labelsPersistAndSurviveResaveAndAlternate", "labelsRejectStaleSelectionAndLimitWithoutPartialWrite",
        "legacyArchiveOmitsEmptyLabelsEvenWithDefaults", "normalizesUnicodeAndRejectsInvalidLabels",
        "globalRenameMergesMembershipsWithoutTouchingOtherMetadata",
        "globalRenameRejectsNewAffectedTitlesAndUnexpectedMerge", "renameKeepsLimitAndCanonicalOrder"],
    "test/legado/OnlineNovelShelfQueryTest.kt": ["labelSearchAndFilterComposeWithExistingFilters"],
    "androidTest/favourites/domain/CategoryMembershipEditorInstrumentedTest.kt": [
        "addOnlyMissingAndRemoveOnlyTargetCategory", "rollbackAndDeletedCategoryRejection"],
}
checks = {}
for key, names in expected.items():
    source_set, rel = key.split("/", 1)
    path = app / source_set / package / rel
    found = set(re.findall(r"@Test\s+fun\s+(\w+)", path.read_text(encoding="utf-8"))) if path.exists() else set()
    missing = sorted(set(names) - found)
    checks[key] = {"required": len(names), "missing": missing}
    if missing:
        errors.append(f"{key}: missing {missing}")
report = {"passed": not errors, "references": sorted(references), "resources": resources,
          "test_declarations": checks, "errors": errors}
out = root / "build/rc16-library-audit.json"
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print(json.dumps(report, ensure_ascii=False, indent=2))
raise SystemExit(1 if errors else 0)
