#!/usr/bin/env python3
"""Read-only inventory of zh-CN resources and likely UI literals. Run from repository root."""
import argparse
import collections
import json
import pathlib
import re
import xml.etree.ElementTree as ET

ROOT = pathlib.Path(__file__).resolve().parents[1]
APP = ROOT / "app" / "src"
RES = APP / "main" / "res"
ANDROID = "{http://schemas.android.com/apk/res/android}"
KINDS = {"string", "plurals", "string-array"}
VISIBLE = re.compile(r'\b(?:Text|setText|setTitle|setMessage|setPositiveButton|setNegativeButton|text|title|subtitle|contentDescription|hint|summary)\s*(?:\(|=)\s*"([^"\n]*)"')
ENGLISH_WORD = re.compile(r"\b[A-Za-z]{3,}\b")
NON_TRANSLATABLE_PREVIEWS = {"Abc", "Chip $it", "HuzaifaKhalid1311"}
ENGLISH = re.compile(r'[A-Za-z]{2,}')
ATTRS = {"text", "title", "summary", "hint", "contentDescription", "dialogTitle", "dialogMessage"}

def inventory(folder):
    keys = collections.defaultdict(list)
    for path in sorted(folder.glob("*.xml")):
        for item in ET.parse(path).getroot():
            if item.tag in KINDS and item.get("name") and item.get("translatable") != "false":
                keys[(item.tag, item.get("name"))].append(str(path.relative_to(ROOT)))
    return keys

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out", type=pathlib.Path)
    parser.add_argument("--strict-resources", action="store_true")
    args = parser.parse_args()
    default, chinese = inventory(RES / "values"), inventory(RES / "values-zh-rCN")
    missing = sorted(default.keys() - chinese.keys())
    dup = {locale: [{"key": key, "files": paths} for key, paths in sorted(data.items()) if len(paths) > 1]
           for locale, data in (("default", default), ("zh-CN", chinese))}
    candidates = []
    for source_set in ("main", "github", "fdroid", "release", "preview", "debug"):
        for path in sorted((APP / source_set).rglob("*")):
            if not path.is_file():
                continue
            rel = str(path.relative_to(ROOT))
            if path.suffix in (".kt", ".java"):
                for number, line in enumerate(path.read_text(encoding="utf-8", errors="replace").splitlines(), 1):
                    if line.lstrip().startswith(("//", "*")):
                        continue
                    for match in VISIBLE.finditer(line):
                        literal = match.group(1)
                        without_interpolation = re.sub(r"\$\{[^}]*\}|\$[A-Za-z_]\w*", "", literal)
                        if literal in NON_TRANSLATABLE_PREVIEWS or not ENGLISH_WORD.search(without_interpolation):
                            continue
                        candidates.append({"file": rel, "line": number, "kind": "code-ui-literal", "text": literal})
            elif path.suffix == ".xml" and path.parent.name.startswith(("layout", "menu", "xml")):
                try:
                    root = ET.parse(path).getroot()
                except ET.ParseError:
                    continue
                for node in root.iter():
                    for attr in ATTRS:
                        value = node.get(ANDROID + attr, "")
                        if value and not value.startswith(("@", "?")) and ENGLISH.search(value):
                            candidates.append({"file": rel, "kind": "xml-ui-literal", "attribute": attr, "text": value})
    report = {"default_translatable_keys": len(default), "matched_keys": len(default.keys() & chinese.keys()),
              "missing": missing, "duplicate_keys": dup, "literal_candidates": candidates,
              "limitations": "Heuristic candidates, not confirmed defects; dynamic labels, multiline expressions, assets and external plugins require separate review."}
    output = json.dumps(report, ensure_ascii=False, indent=2)
    if args.out:
        args.out.parent.mkdir(parents=True, exist_ok=True)
        args.out.write_text(output + "\n", encoding="utf-8")
    else:
        print(output)
    return int(args.strict_resources and (bool(missing) or any(dup.values())))

if __name__ == "__main__":
    raise SystemExit(main())
