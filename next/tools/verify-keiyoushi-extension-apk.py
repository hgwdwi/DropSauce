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
from urllib.parse import quote, urlparse


PACKAGE = "eu.kanade.tachiyomi.extension.zh.baozimhorg"
EXPECTED_SOURCE = "GoDa漫画"
MAX_APK_BYTES = 50 * 1024 * 1024
MAX_RELEASE_METADATA_BYTES = 16 * 1024 * 1024
# Same long-lived trust anchor as the application's Keiyoushi repository preset.
# A change requires an independently verified upstream rotation, not a live-index override.
PINNED_SIGNER = "9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2"
OFFICIAL_RELEASE_PREFIX = "/keiyoushi/extensions/releases/download/"


def run(command: list[str]) -> str:
    result = subprocess.run(command, check=True, capture_output=True, text=True)
    return result.stdout + result.stderr


def verify_catalog_signer(index: dict, legacy_repo: dict | None = None) -> str:
    """The modern store declares its signer directly; never trust that value alone."""
    index_signer = str(index.get("signingKey", "")).lower()
    if not re.fullmatch(r"[0-9a-f]{64}", index_signer):
        raise SystemExit("FAIL: index.json signingKey is missing or malformed")
    if index_signer != PINNED_SIGNER:
        raise SystemExit("FAIL: index.json signingKey differs from the pinned Keiyoushi signer")
    if legacy_repo is not None:
        legacy_signer = str(legacy_repo.get("meta", {}).get("signingKeyFingerprint", "")).lower()
        if legacy_signer != PINNED_SIGNER:
            raise SystemExit("FAIL: supplied legacy repo.json differs from the pinned signer")
    return PINNED_SIGNER


def find_catalog_entry(index: dict) -> dict:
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
    if not re.fullmatch(r"1\.6\.\d+", str(entry.get("versionName", ""))):
        raise SystemExit("FAIL: invalid GoDa catalog versionName")
    if not re.fullmatch(r"[1-9]\d*", str(entry.get("versionCode", ""))):
        raise SystemExit("FAIL: invalid GoDa catalog versionCode")
    return entry


def release_coordinates(entry: dict) -> tuple[str, str, str]:
    apk_url = str(entry.get("resources", {}).get("apkUrl", ""))
    parsed = urlparse(apk_url)
    if (parsed.scheme != "https" or parsed.netloc.lower() != "github.com"
            or not parsed.path.startswith(OFFICIAL_RELEASE_PREFIX)
            or parsed.params or parsed.query or parsed.fragment):
        raise SystemExit(f"FAIL: APK URL is outside the official Keiyoushi HTTPS release path: {apk_url!r}")
    parts = parsed.path.removeprefix(OFFICIAL_RELEASE_PREFIX).split("/")
    expected_filename = f"tachiyomi-zh.baozimhorg-v{entry['versionName']}.apk"
    if (len(parts) != 2 or not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._-]*", parts[0])
            or parts[1] != expected_filename):
        raise SystemExit("FAIL: APK release tag or filename does not match the GoDa catalog")
    return parts[0], parts[1], apk_url


def verify_release_asset(release: dict, tag: str, filename: str, apk_url: str) -> tuple[str, int]:
    if release.get("tag_name") != tag:
        raise SystemExit("FAIL: GitHub release tag differs from catalog URL")
    matches = [asset for asset in release.get("assets", []) if asset.get("name") == filename]
    if len(matches) != 1:
        raise SystemExit("FAIL: GitHub release does not contain exactly one matching APK asset")
    asset = matches[0]
    if asset.get("browser_download_url") != apk_url:
        raise SystemExit("FAIL: GitHub release asset URL differs from catalog URL")
    digest = str(asset.get("digest", "")).lower()
    if not re.fullmatch(r"sha256:[0-9a-f]{64}", digest):
        raise SystemExit("FAIL: GitHub release does not publish a SHA-256 APK asset digest")
    size = asset.get("size", 0)
    if type(size) is not int or not 0 < size <= MAX_APK_BYTES:
        raise SystemExit("FAIL: GitHub release APK asset size is invalid")
    return digest.removeprefix("sha256:"), size


def verify_apk_bytes(apk_path: Path, expected_sha256: str, expected_size: int) -> tuple[str, int]:
    apk_size = apk_path.stat().st_size
    if not 0 < apk_size <= MAX_APK_BYTES or apk_size != expected_size:
        raise SystemExit(f"FAIL: APK size differs from release metadata: {apk_size} vs {expected_size}")
    apk_sha256 = hashlib.sha256(apk_path.read_bytes()).hexdigest()
    if apk_sha256 != expected_sha256:
        raise SystemExit("FAIL: downloaded APK SHA-256 differs from official release asset digest")
    return apk_sha256, apk_size


def verify_signature_output(signature_output: str, expected_signer: str) -> set[str]:
    signer_digests = {
        value.replace(":", "").lower()
        for value in re.findall(r"certificate SHA-256 digest:\s*([0-9a-fA-F:]+)", signature_output, re.IGNORECASE)
    }
    if signer_digests != {expected_signer}:
        raise SystemExit(
            "FAIL: APK signer does not match the pinned Keiyoushi fingerprint; "
            f"pinned={expected_signer}, apk={sorted(signer_digests)}"
        )
    return signer_digests


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--repo-json", type=Path, help="Optional archived legacy metadata; checked if supplied")
    parser.add_argument("--index-json", required=True, type=Path)
    parser.add_argument("--output-dir", required=True, type=Path)
    parser.add_argument("--apksigner", required=True)
    parser.add_argument("--aapt", required=True)
    args = parser.parse_args()

    index = json.loads(args.index_json.read_text(encoding="utf-8"))
    legacy_repo = json.loads(args.repo_json.read_text(encoding="utf-8")) if args.repo_json else None
    expected_signer = verify_catalog_signer(index, legacy_repo)
    entry = find_catalog_entry(index)
    release_tag, apk_filename, apk_url = release_coordinates(entry)

    args.output_dir.mkdir(parents=True, exist_ok=True)
    release_path = args.output_dir / "release.json"
    run([
        "curl", "--fail", "--silent", "--show-error", "--location",
        "--proto", "=https", "--proto-redir", "=https",
        "--max-filesize", str(MAX_RELEASE_METADATA_BYTES),
        "--header", "Accept: application/vnd.github+json",
        "https://api.github.com/repos/keiyoushi/extensions/releases/tags/" + quote(release_tag, safe=""),
        "-o", str(release_path),
    ])
    release = json.loads(release_path.read_text(encoding="utf-8"))
    expected_sha256, expected_size = verify_release_asset(release, release_tag, apk_filename, apk_url)

    apk_path = args.output_dir / "GoDa-baozimhorg.apk"
    run([
        "curl", "--fail", "--silent", "--show-error", "--location",
        "--proto", "=https", "--proto-redir", "=https",
        "--max-filesize", str(MAX_APK_BYTES), apk_url, "-o", str(apk_path)
    ])
    apk_sha256, apk_size = verify_apk_bytes(apk_path, expected_sha256, expected_size)
    signature_output = run([args.apksigner, "verify", "--verbose", "--print-certs", str(apk_path)])
    signer_digests = verify_signature_output(signature_output, expected_signer)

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
        "catalog_signer_matches_pinned_fingerprint": True,
        "release_tag": release_tag,
        "release_asset_sha256": expected_sha256,
        "release_asset_size_bytes": expected_size,
        "release_asset_digest_match": True,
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
    report_path.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    (args.output_dir / "GODA_APK_STATIC_PREFLIGHT.txt").write_text(
        "\n".join([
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
            "PINNED_CATALOG_SIGNER_MATCH=YES",
            "RELEASE_ASSET_DIGEST_MATCH=YES",
            "CATALOG_MANIFEST_MATCH=YES",
            "NEXT_STAGE=EXPLICIT_OPT_IN_LIVE_EMULATOR_TEST",
        ]) + "\n",
        encoding="utf-8",
    )
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())
