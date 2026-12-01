#!/usr/bin/env python3
"""Offline Legado inventory. Never executes rules, contacts URLs or prints source content."""
import argparse
import collections
import hashlib
import json
import pathlib
import re
import sys

FIELDS = ("jsLib", "loginUrl", "loginUi", "loginCheckJs", "coverDecodeJs",
          "bookUrlPattern", "exploreUrl", "exploreScreen", "ruleReview", "ruleExplore", "concurrentRate")
REQUIRED = {"ruleSearch": ("bookList", "name", "bookUrl"),
            "ruleToc": ("chapterList", "chapterName", "chapterUrl"), "ruleContent": ("content",)}
JS = re.compile(r"@js:|<js>|\{\{[^}]*java\.", re.I)
LIMIT = 4 * 1024 * 1024

def present(value):
    return value not in (None, "", {}, [])

def inspect(raw):
    if len(raw) > LIMIT:
        raise ValueError("File exceeds 4 MiB audit limit")
    entries = json.loads(raw.decode("utf-8-sig"))
    if isinstance(entries, dict):
        entries = [entries]
    if not isinstance(entries, list) or not 1 <= len(entries) <= 2000 or not all(isinstance(x, dict) for x in entries):
        raise ValueError("Expected 1–2000 source objects")
    counts = collections.Counter(str(x.get("bookSourceType", 0)) for x in entries)
    urls = collections.Counter(str(x.get("bookSourceUrl", "")) for x in entries)
    missing = sum(any(not isinstance(x.get(group), dict) or not x[group].get(field)
                      for group, fields in REQUIRED.items() for field in fields) for x in entries)
    return {"sha256": hashlib.sha256(raw).hexdigest(), "bytes": len(raw), "entries": len(entries),
            "source_types": dict(counts), "enabled": sum(x.get("enabled", True) is not False for x in entries),
            "duplicate_url_entries": sum(n - 1 for n in urls.values() if n > 1),
            "nonempty_preflight_fields": {k: sum(present(x.get(k)) for x in entries) for k in FIELDS},
            "entries_with_preflight_fields": sum(any(present(x.get(k)) for k in FIELDS) for x in entries),
            "entries_with_js_markers": sum(bool(JS.search(json.dumps(x, ensure_ascii=False))) for x in entries),
            "entries_missing_required_rules": missing,
            "full_android_preflight_executed": False, "network_requests": 0}

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("files", nargs="+", type=pathlib.Path)
    args = parser.parse_args()
    reports = {}
    for path in args.files:
        with path.open("rb") as stream:
            raw = stream.read(LIMIT + 1)
        result = inspect(raw)
        if result["sha256"] not in reports:
            reports[result["sha256"]] = result
    print(json.dumps({"input_files": len(args.files), "unique_files": len(reports),
                      "reports": list(reports.values())}, ensure_ascii=False, indent=2))

if __name__ == "__main__":
    try:
        main()
    except (OSError, ValueError, UnicodeError) as e:
        print("Source audit failed: " + type(e).__name__, file=sys.stderr)
        raise SystemExit(1)
