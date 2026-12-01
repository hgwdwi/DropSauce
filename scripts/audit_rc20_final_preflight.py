#!/usr/bin/env python3
"""RC20 preflight: enforce the temporary updater hold and track promotion blockers."""
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(__file__).resolve().parents[1]
main = root / "app/src/main"
src = main / "kotlin/org/koitharu/kotatsu"
errors = []
checks = {
    "core/github/AppUpdateRepository.kt": [
        r"fun isUpdateSupported\(\): Boolean = false",
        r"fun getAvailableVersions\(\): List<AppVersion> \{\s*if \(!isUpdateSupported\(\)\) return emptyList\(\)",
        r"if \(!isUpdateSupported\(\)\) \{\s*availableUpdate.value = null\s*return@withContext null",
    ],
    "settings/about/AppUpdateViewModel.kt": [
        r"fun isUpdateSupported\(\): Boolean = repository.isUpdateSupported\(\)",
        r"fun startDownload\(\) \{\s*if \(!isUpdateSupported\(\)\) return",
        r"fun onDownloadComplete\(intent: Intent\) \{\s*if \(!isUpdateSupported\(\)\) return",
    ],
    "settings/about/AppUpdateActivity.kt": [
        r"if \(!viewModel.isUpdateSupported\(\)\) \{\s*finish\(\)\s*return\s*\}",
        r"if \(::downloadReceiver.isInitialized\) unregisterReceiver\(downloadReceiver\)",
        r"private fun doUpdate\(\) \{\s*if \(!viewModel.isUpdateSupported\(\)\) return",
        r"private fun openInBrowser\(\) \{\s*if \(!viewModel.isUpdateSupported\(\)\) return",
    ],
    "settings/about/AboutSettingsFragment.kt": [
        r"R.string.rc20_fork_repository",
        r"R.string.rc20_fork_user_manual",
    ],
}
for name, patterns in checks.items():
    source = (src / name).read_text(encoding="utf-8")
    for pattern in patterns:
        if not re.search(pattern, source):
            errors.append(f"{name}: missing hold/identity guard {pattern}")
links = {e.get("name"): e.text for e in ET.parse(main / "res/values/rc20_fork_links.xml").getroot().findall("string")}
if links.get("rc20_fork_repository") != "https://github.com/hgwdwi/DropSauce":
    errors.append("Incorrect fork repository")
if links.get("rc20_fork_user_manual") != "https://github.com/hgwdwi/DropSauce/blob/feat/rc20-release-readiness/docs/USER_GUIDE_ZH.md":
    errors.append("Incorrect candidate user guide link")
matrix = json.loads((root / "qa/rc19_acceptance_matrix.json").read_text(encoding="utf-8"))
blockers = [c["id"] for c in matrix["cases"] if c["priority"] == "P0" and c["status"] != "PASS"]
report = {"passed":not errors,"static_guards_checked":sum(map(len,checks.values())),
          "errors":errors,"unresolved_p0":blockers,"app_update_enabled":False,
          "runtime_security_verified":False,"publication_authorized":False}
out = root / "build/rc20-final-preflight.json"
out.parent.mkdir(parents=True,exist_ok=True)
out.write_text(json.dumps(report,indent=2)+"\n",encoding="utf-8")
print(json.dumps(report,indent=2))
raise SystemExit(bool(errors))
