#!/usr/bin/env python3
"""Verify fork documentation paths and prevent obvious upstream download/cert claims."""
import json
import re
from pathlib import Path

root = Path(__file__).resolve().parents[1]
required = ["README.md", "docs/USER_GUIDE_ZH.md", "docs/INSTALL_ZH.md",
            "docs/PRIVACY_BACKUP_ZH.md", "docs/DISTRIBUTION_NOTICES.md"]
errors = []
for name in required:
    path = root / name
    if not path.is_file():
        errors.append("Missing document: " + name)
        continue
    content = path.read_text(encoding="utf-8")
    if not content.strip():
        errors.append("Empty document: " + name)
    for link in re.findall(r"\]\(([^)]+)\)", content):
        if "://" in link or link.startswith("#"):
            continue
        target = (path.parent / link.split("#", 1)[0]).resolve()
        if not target.is_relative_to(root) or not target.exists():
            errors.append(f"{name}: missing local link {link}")
readme = (root / "README.md").read_text(encoding="utf-8")
for forbidden in ("HuzaifaKhalid1311/DropSauce/releases", "B8:4B:C7:C7:0A:5C",
                  "9A:11:C9:FC:90:C6", "online source reading is not yet integrated"):
    if forbidden in readme:
        errors.append("Stale upstream claim in README: " + forbidden)
for marker in ("https://github.com/hgwdwi/DropSauce/actions", "GPL", "尚未正式发布",
               "io.github.hgwdwi.tsubakireader.preview", "Kotatsu", "LNReader", "Mihon"):
    if marker not in readme:
        errors.append("README missing " + marker)
report = {"passed": not errors, "documents": required, "errors": errors,
          "license_review_completed": False, "release_authorized": False}
out = root / "build/rc20-documentation-audit.json"
out.parent.mkdir(parents=True, exist_ok=True)
out.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print(json.dumps(report, ensure_ascii=False, indent=2))
raise SystemExit(bool(errors))
