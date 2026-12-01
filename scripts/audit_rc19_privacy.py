#!/usr/bin/env python3
"""Check RC19 online-data platform backup exclusions."""
import json
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(__file__).resolve().parents[1]
main = root / "app/src/main"
android = "{http://schemas.android.com/apk/res/android}"
errors = []
manifest = ET.parse(main / "AndroidManifest.xml").getroot()
app = manifest.find("application")
expected = {("file", "legado/"), ("sharedpref", "legado_online_novel_progress_v1.xml"),
            ("sharedpref", "online_book_reading_profiles.xml"),
            ("sharedpref", "local_book_typography.xml"),
            ("sharedpref", "comic_book_zoom.xml")}
def check(node, label):
    found = {(e.get("domain"), e.get("path")) for e in node.findall("exclude")} if node is not None else set()
    if not expected <= found:
        errors.append(f"{label}: missing exclusions {sorted(expected - found)}")
if app is None or app.get(android+"fullBackupContent") != "@xml/rc19_full_backup_rules" or app.get(android+"dataExtractionRules") != "@xml/rc19_data_extraction_rules":
    errors.append("Manifest backup rule references missing")
legacy = ET.parse(main / "res/xml/rc19_full_backup_rules.xml").getroot()
modern = ET.parse(main / "res/xml/rc19_data_extraction_rules.xml").getroot()
if legacy.tag != "full-backup-content" or modern.tag != "data-extraction-rules":
    errors.append("Unexpected rules root")
check(legacy, "legacy")
check(modern.find("cloud-backup"), "cloud")
check(modern.find("device-transfer"), "transfer")
report = {"passed":not errors,"errors":errors,"excluded_paths":sorted(expected),
          "platform_backup_executed":False,
          "permission_names":sorted(e.get(android+"name") for e in manifest.findall("uses-permission"))}
out = root / "build/rc19-privacy-audit.json"
out.parent.mkdir(parents=True,exist_ok=True)
out.write_text(json.dumps(report,indent=2)+"\n",encoding="utf-8")
print(json.dumps(report,indent=2))
raise SystemExit(bool(errors))
