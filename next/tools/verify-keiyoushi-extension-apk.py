#!/usr/bin/env python3
"""Download and statically verify one official Keiyoushi APK; never execute it."""
from __future__ import annotations

import argparse
import hashlib
import json
import re
import subprocess
import sys
from pathlib import Path
from urllib.parse import urlparse


PACKAGE = "eu.kanade.tachiyomi.extension.zh.baozimhorg"
EXPECTED_SOURCE = "GoDa漫画"
MAX_APK_BYTES = 50 * 1024 * 1024


def run(command: list[str]) -> str:
    result = subprocess.run(command, check=True, capture_output=True, text=True)
    return result.stdout + result.stderr


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--repo-json", required=True, type=Path)
    parser.add_argument("--index-json", required=True, type=Path)
    parser.add_argument("--output-dir", required=True, type=Path)
    parser.add_argument("--apksigner", required=True)
    parser.add_argument("--aapt", required=True)
    args = parser.parse_args()

    repo = json.loads(args.repo_json.read_text(encoding="utf-8"))
    index = json.loads(args.index_json.read_text(encoding="utf-8"))
    expected_signer = str(repo.get("meta", {}).get("signingKeyFingerprint", "")).lower()
    index_signer = str(index.get("signingKey", "")).lower()
    if not re.fullmatch(r"[0-9a-f]{64}", expected_signer):
        raise SystemExit("FAIL: repo.json signingKeyFingerprint is missing or malformed")
    if expected_signer != index_signer:
        raise SystemExit("FAIL: repo.json and index.json signing fingerprints disagree")

    extensions = index.get("extensionList", {}).get("extensions", [])
    matches = [item for item in extensions if item.get("packageName") == PACKAGE]
    if len(matches) != 1:
        raise SystemExit(f"FAIL: expected exactly one catalog entry for {PACKAGE}; found {len(matches)}")
    entry = matches[0]
    source_names = [source.get("name", "") for source in entry.get("sources", [])]
    if EXPECTED_SOURCE not in source_names:
        raise SystemExit(f"FAIL: expected source {EXPECTED_SOURCE!r} not present: {source_names}")
    if entry.get("extensionLib") != "1.6":
        raise SystemExit(f"FAIL: unsupported extensionLib: {entry.get('extensionLib')!r}")
    apk_url = str(entry.get("resources", {}).get("apkUrl", ""))
    parsed = urlparse(apk_url)
    if parsed.scheme != "https" or parsed.netloc.lower() != "github.com" or not parsed.path.startswith("/keiyoushi/extensions/releases/download/"):
        raise SystemExit(f"FAIL: APK URL is outside the official Keiyoushi GitHub release path: {apk_url!r}")

    args.output_dir.mkdir(parents=True, exist_ok=True)
    apk_path = args.output_dir / "GoDa-baozimhorg.apk"
    run([
        "curl", "--fail", "--silent", "--show-error", "--location",
        "--proto", "=https", "--proto-redir", "=https",
        "--max-filesize", str(MAX_APK_BYTES), apk_url, "-o", str(apk_path)
    ])
    apk_size = apk_path.stat().st_size
    if apk_size <= 0 or apk_size > MAX_APK_BYTES:
        raise SystemExit(f"FAIL: APK size outside bounds: {apk_size}")

    apk_sha256 = hashlib.sha256(apk_path.read_bytes()).hexdigest()
    signature_output = run([args.apksigner, "verify", "--verbose", "--print-certs", str(apk_path)])
    signer_digests = {
        value.replace(":", "").lower()
        for value in re.findall(r"certificate SHA-256 digest:\\s*([0-9a-fA-F:]+)", signature_output, re.IGNORECASE)
    }
    if not signer_digests:
        raise SystemExit("FAIL: apksigner did not report a signer certificate SHA-256 digest")
    if signer_digests != {expected_signer}:
        raise SystemExit(
            "FAIL: APK signer does not match the live Keiyoushi repository fingerprint; "
            f"repo={expected_signer}, apk={sorted(signer_digests)}"
        )

    badging = run([args.aapt, "dump", "badging", str(apk_path)])
    package_match = re.search(
        r"^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'",
        badging,
        re.MULTILINE,
    )
    if not package_match:
        raise SystemExit("FAIL: unable to read APK package/version from AndroidManifest")
    actual_package, actual_code, actual_version = package_match.groups()
    expected_code = str(entry.get("versionCode", ""))
    expected_version = str(entry.get("versionName", ""))
    if actual_package != PACKAGE or actual_code != expected_code or actual_version != expected_version:
        raise SystemExit(
            "FAIL: APK manifest does not match catalog: "
            f"apk=({actual_package},{actual_code},{actual_version}) "
            f"catalog=({PACKAGE},{expected_code},{expected_version})"
        )

    report = {
        "status": "PASS_STATIC_PREFLIGHT_ONLY",
        "executed": False,
        "repository": "https://github.com/keiyoushi/extensions",
        "repository_signing_fingerprint_sha256": expected_signer,
        "catalog_package": PACKAGE,
        "source_name": EXPECTED_SOURCE,
        "extension_version": actual_version,
        "version_code": int(actual_code),
        "extension_lib": entry.get("extensionLib"),
        "apk_url": apk_url,
        "apk_sha256": apk_sha256,
        "apk_size_bytes": apk_size,
        "apk_signer_fingerprints_sha256": sorted(signer_digests),
        "signature_verified_by_apksigner": True,
        "package_and_version_match_catalog": True,
        "third_party_code_executed": False,
        "limitations": [
            "Static integrity and signer checks do not prove the APK is malware-free.",
            "The live extension test remains a separate explicit opt-in on a disposable emulator.",
            "Website search, chapter retrieval and image decoding have not been tested by this preflight."
        ],
    }
    report_path = args.output_dir / "GODA_APK_STATIC_PREFLIGHT.json"
    report_path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\\n", encoding="utf-8")
    (args.output_dir / "GODA_APK_STATIC_PREFLIGHT.txt").write_text(
        "\\n".join([
            "GODA_APK_STATIC_PREFLIGHT=PASS",
            "THIRD_PARTY_CODE_EXECUTED=NO",
            f"PACKAGE={PACKAGE}",
            f"SOURCE={EXPECTED_SOURCE}",
            f"VERSION={actual_version}",
            f"VERSION_CODE={actual_code}",
            f"APK_SHA256={apk_sha256}",
            f"APK_SIZE_BYTES={apk_size}",
            f"REPOSITORY_SIGNER_SHA256={expected_signer}",
            "SIGNATURE_VERIFIED=YES",
            "CATALOG_MANIFEST_MATCH=YES",
            "NEXT_STAGE=EXPLICIT_OPT_IN_LIVE_EMULATOR_TEST",
        ]) + "\\n",
        encoding="utf-8",
    )
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
