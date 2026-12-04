"""Build a PRIVATE Preview APK with explicitly authorized local Legado exports.
No uploads, site requests, or source-rule execution. Gradle may fetch dependencies.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import zipfile

ASSET = "app/src/main/assets/legado/novel-source-pack.json"
ZIP_ASSET = "assets/legado/novel-source-pack.json"
LIMIT = 4 * 1024 * 1024
MAX_SOURCES = 2000

def digest(data):
    return hashlib.sha256(data).hexdigest()

def no_duplicates(pairs):
    out = {}
    for key, value in pairs:
        if key in out:
            raise ValueError("Duplicate JSON key")
        out[key] = value
    return out

def reject_constant(value):
    raise ValueError("Nonstandard JSON constant")

def prepare(paths):
    """Last selected file wins at an exact URL; preserve the first URL order."""
    merged = {}
    count = 0
    for path in paths:
        with path.open("rb") as f:
            data = f.read(LIMIT + 1)
        if not 0 < len(data) <= LIMIT:
            raise ValueError("Input size exceeds limit")
        obj = json.loads(data.decode("utf-8-sig"), object_pairs_hook=no_duplicates,
                         parse_constant=reject_constant)
        entries = obj if isinstance(obj, list) else [obj]
        if not entries:
            raise ValueError("Empty export")
        count += len(entries)
        if count > MAX_SOURCES:
            raise ValueError("Input source count exceeds limit")
        for item in entries:
            if not isinstance(item, dict):
                raise ValueError("Expected source object")
            name, url = item.get("bookSourceName"), item.get("bookSourceUrl")
            if not isinstance(name, str) or not name.strip() or not isinstance(url, str) or not url.strip():
                raise ValueError("Missing source name or URL")
            merged[url] = item
    if not merged:
        raise ValueError("No sources")
    data = json.dumps(list(merged.values()), ensure_ascii=False, allow_nan=False,
                      separators=(",", ":")).encode("utf-8")
    if len(data) > LIMIT:
        raise ValueError("Merged source pack exceeds limit")
    return data, {"input_records": count, "unique_urls": len(merged),
                  "duplicates": count - len(merged)}

def git(root, *args):
    result = subprocess.run(["git", *args], cwd=root, check=True, capture_output=True, text=True)
    return result.stdout.strip()

def check_apk(apk, data):
    with zipfile.ZipFile(apk) as z:
        if z.namelist().count(ZIP_ASSET) != 1:
            raise ValueError("Missing or duplicate private APK asset")
        with z.open(ZIP_ASSET) as f:
            if f.read(LIMIT + 1) != data:
                raise ValueError("Packaged asset differs from prepared pack")
        if z.testzip() is not None:
            raise ValueError("APK ZIP integrity failed")

def build(root, inputs, output, expected_commit):
    root = root.resolve(strict=True)
    output = output.resolve()
    if output == root or root in output.parents:
        raise ValueError("Output must be outside repository")
    if output.exists():
        raise ValueError("Choose a new output directory")
    if git(root, "rev-parse", "HEAD") != expected_commit:
        raise ValueError("Unexpected checkout commit")
    if git(root, "status", "--porcelain", "--untracked-files=no"):
        raise ValueError("Tracked checkout is dirty")
    if git(root, "ls-files", "--", ASSET):
        raise ValueError("Private asset is tracked")
    if not git(root, "check-ignore", "--", ASSET):
        raise ValueError("Private asset is not ignored")
    asset = root / ASSET
    if asset.exists() or asset.is_symlink():
        raise ValueError("Existing private asset; refusing overwrite")
    if any(p.is_symlink() for p in asset.parents if p != root and root in p.parents):
        raise ValueError("Symlinked asset directory")
    data, counts = prepare(inputs)
    output.mkdir(parents=True, exist_ok=False)
    asset.parent.mkdir(parents=True, exist_ok=True)
    command = ["cmd.exe", "/d", "/c", "gradlew.bat"] if os.name == "nt" else ["./gradlew"]
    created = False
    try:
        with asset.open("xb") as f:
            created = True
            f.write(data)
        # Clean first to prevent a stale public APK or stale private resource from being selected.
        subprocess.run(command + [":app:clean", ":app:assembleGithubPreview", "--no-daemon",
                                  "--console=plain"], cwd=root, check=True)
        apks = sorted((root / "app/build/outputs/apk/github/preview").rglob("*.apk"))
        if len(apks) != 1:
            raise ValueError("Expected exactly one Preview APK")
        check_apk(apks[0], data)
        apk_bytes = apks[0].read_bytes()
    finally:
        if created:
            # Attempt cleanup even if removal of the temporary asset fails.
            try:
                asset.unlink()
            finally:
                subprocess.run(command + [":app:clean", "--no-daemon", "--console=plain"],
                               cwd=root, check=True)

    # Publish neither the APK nor the success report unless cleanup completed.
    dest = output / ("DropSauce-PRIVATE-" + expected_commit[:12] + ".apk")
    report = {**counts, "commit": expected_commit, "pack_sha256": digest(data),
              "apk_sha256": digest(apk_bytes), "packaged_asset_verified": True,
              "post_build_cleanup_verified": True,
              "live_reading_verified": False, "private": True}
    with dest.open("xb") as f:
        f.write(apk_bytes)
    with (output / "PRIVATE-build-report.json").open("x", encoding="utf-8") as f:
        json.dump(report, f, indent=2)
    print(json.dumps(report, indent=2))


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--repo", required=True, type=Path)
    p.add_argument("--source", required=True, type=Path, nargs="+",
                   help="Authorized exports; last file wins on an exact duplicate URL")
    p.add_argument("--output", required=True, type=Path)
    p.add_argument("--expected-commit", required=True)
    p.add_argument("--confirm-private", action="store_true")
    args = p.parse_args()
    if not args.confirm_private:
        p.error("Confirm authorization and private-only packaging with --confirm-private")
    if len(args.expected_commit) != 40 or any(c not in "0123456789abcdef" for c in args.expected_commit):
        p.error("Expected full lowercase commit SHA")
    build(args.repo, args.source, args.output, args.expected_commit)

if __name__ == "__main__":
    main()
