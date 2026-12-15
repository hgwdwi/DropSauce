#!/usr/bin/env python3
"""Static-only verification of the official Copy20 CopyManga extension APK.

This script reads release metadata, verifies the downloaded archive digest and Android
signing certificate, then inspects package/version/extension API metadata. It never
installs, imports, loads, or executes APK code.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import math
import re
import struct
import subprocess
from pathlib import Path
from urllib.parse import urlparse


PACKAGE = "eu.kanade.tachiyomi.extension.zh.copymanga"
SOURCE_NAME = "拷贝漫画"
MAX_APK_BYTES = 50 * 1024 * 1024


def run(command: list[str]) -> str:
    result = subprocess.run(command, check=True, capture_output=True, text=True)
    return result.stdout + result.stderr


def parse_extension_api(manifest: str) -> str | float | int | None:
    """Read tachiyomix.extensionLib from one aapt meta-data element.

    Android encodes numeric manifest values as typed binary values. In particular,
    extensionLib=1.6 is a TYPE_FLOAT (0x04), which aapt prints as
    (type 0x04)0x3fcccccd rather than the source literal.
    """
    for match in re.finditer(
        r"(?ms)^\s*E:\s*meta-data\b(.*?)(?=^\s*E:\s*|\Z)",
        manifest,
    ):
        block = match.group(1)
        name_match = re.search(
            r'^\s*A:\s*android:name(?:\([^)]*\))?="([^"]+)"',
            block,
            re.MULTILINE,
        )
        if not name_match or name_match.group(1) != "tachiyomix.extensionLib":
            continue

        value_match = re.search(
            r"^\s*A:\s*android:value(?:\([^)]*\))?=(.*)$",
            block,
            re.MULTILINE,
        )
        if not value_match:
            return None
        raw = value_match.group(1).strip()

        quoted = re.match(r'^"([^"]+)"', raw)
        if quoted:
            return quoted.group(1)

        typed = re.match(
            r"^\(type\s+0x([0-9a-fA-F]+)\)0x([0-9a-fA-F]+)",
            raw,
        )
        if typed:
            value_type = int(typed.group(1), 16)
            data = int(typed.group(2), 16)
            if value_type == 0x04:  # TYPE_FLOAT
                return struct.unpack(">f", data.to_bytes(4, "big"))[0]
            if value_type == 0x10:  # TYPE_INT_DEC
                return data
        return raw.split(maxsplit=1)[0] if raw else None
    return None


def extension_api_matches(value: str | float | int | None) -> bool:
    if isinstance(value, (float, int)):
        return math.isclose(float(value), 1.6, rel_tol=0.0, abs_tol=1e-6)
    return value == "1.6"


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--repo-json", required=True, type=Path)
    parser.add_argument("--index-json", required=True, type=Path)
    parser.add_argument("--release-json", required=True, type=Path)
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--output-dir", required=True, type=Path)
    parser.add_argument("--apksigner", required=True)
    parser.add_argument("--aapt", required=True)
    args = parser.parse_args()

    repo = json.loads(args.repo_json.read_text(encoding="utf-8"))
    index = json.loads(args.index_json.read_text(encoding="utf-8"))
    release = json.loads(args.release_json.read_text(encoding="utf-8"))

    expected_signer = str(repo.get("meta", {}).get("signingKeyFingerprint", "")).lower()
    if not re.fullmatch(r"[0-9a-f]{64}", expected_signer):
        raise SystemExit("FAIL: Copy20 repo.json signingKeyFingerprint is missing or malformed")

    matches = [item for item in index if item.get("pkg") == PACKAGE]
    if len(matches) != 1:
        raise SystemExit(f"FAIL: expected exactly one CopyManga catalog entry; found {len(matches)}")
    entry = matches[0]
    if SOURCE_NAME not in [source.get("name", "") for source in entry.get("sources", [])]:
        raise SystemExit("FAIL: CopyManga source name is missing from the catalog")
    if entry.get("lang") != "zh" or entry.get("nsfw") != 1:
        raise SystemExit("FAIL: CopyManga language / 18+ catalog metadata changed")

    version = str(entry.get("version", ""))
    version_code = str(entry.get("code", ""))
    apk_name = str(entry.get("apk", ""))
    if not re.fullmatch(r"1\.6\.\d+", version) or not version_code.isdigit():
        raise SystemExit("FAIL: invalid CopyManga version metadata")
    if apk_name != f"tachiyomi-zh.copymanga-v{version}.apk":
        raise SystemExit(f"FAIL: APK filename does not match catalog version: {apk_name!r}")

    tag = str(release.get("tag_name", ""))
    if tag != f"v{version}":
        raise SystemExit(f"FAIL: release tag {tag!r} does not match catalog version {version!r}")
    assets = [asset for asset in release.get("assets", []) if asset.get("name") == apk_name]
    if len(assets) != 1:
        raise SystemExit(f"FAIL: release does not contain exactly one asset named {apk_name}")
    asset = assets[0]
    download_url = str(asset.get("browser_download_url", ""))
    parsed = urlparse(download_url)
    if (parsed.scheme != "https" or parsed.netloc.lower() != "github.com" or
            not parsed.path.startswith("/LittleSurvival/copymanga-copy20/releases/download/")):
        raise SystemExit("FAIL: APK URL is outside the official Copy20 GitHub release path")

    expected_digest = str(asset.get("digest", "")).lower()
    if not re.fullmatch(r"sha256:[0-9a-f]{64}", expected_digest):
        raise SystemExit("FAIL: GitHub release does not publish a SHA-256 asset digest")
    expected_sha256 = expected_digest.removeprefix("sha256:")
    expected_size = int(asset.get("size", 0))
    apk_size = args.apk.stat().st_size
    if apk_size <= 0 or apk_size > MAX_APK_BYTES or apk_size != expected_size:
        raise SystemExit(f"FAIL: APK size mismatch or out of bounds: {apk_size} vs {expected_size}")
    apk_sha256 = hashlib.sha256(args.apk.read_bytes()).hexdigest()
    if apk_sha256 != expected_sha256:
        raise SystemExit("FAIL: downloaded APK SHA-256 differs from GitHub release asset digest")

    signature_output = run([
        args.apksigner, "verify", "--verbose", "--print-certs", str(args.apk)
    ])
    signer_digests = {
        value.replace(":", "").lower()
        for value in re.findall(
            r"certificate SHA-256 digest:\s*([0-9a-fA-F:]+)",
            signature_output,
            re.IGNORECASE,
        )
    }
    if signer_digests != {expected_signer}:
        raise SystemExit(
            "FAIL: APK signing certificate does not match Copy20 repo.json; "
            f"repo={expected_signer}, apk={sorted(signer_digests)}"
        )

    badging = run([args.aapt, "dump", "badging", str(args.apk)])
    package_match = re.search(
        r"^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'",
        badging,
        re.MULTILINE,
    )
    if not package_match:
        raise SystemExit("FAIL: unable to read APK package/version from AndroidManifest")
    actual_package, actual_code, actual_version = package_match.groups()
    if (actual_package, actual_code, actual_version) != (PACKAGE, version_code, version):
        raise SystemExit(
            "FAIL: APK manifest differs from Copy20 index: "
            f"apk=({actual_package},{actual_code},{actual_version}) "
            f"index=({PACKAGE},{version_code},{version})"
        )

    manifest = run([args.aapt, "dump", "xmltree", str(args.apk), "AndroidManifest.xml"])
    extension_api_value = parse_extension_api(manifest)
    if not extension_api_matches(extension_api_value):
        raise SystemExit(
            "FAIL: expected extension API 1.6, found "
            + ("missing" if extension_api_value is None else str(extension_api_value))
        )
    extension_api = "1.6"

    args.output_dir.mkdir(parents=True, exist_ok=True)
    report = {
        "status": "PASS_STATIC_PREFLIGHT_ONLY",
        "executed": False,
        "repository": "https://github.com/LittleSurvival/copymanga-copy20",
        "release_tag": tag,
        "catalog_package": PACKAGE,
        "source_name": SOURCE_NAME,
        "language": entry.get("lang"),
        "nsfw": entry.get("nsfw"),
        "version": actual_version,
        "version_code": int(actual_code),
        "extension_api": extension_api,
        "apk_sha256": apk_sha256,
        "apk_size_bytes": apk_size,
        "repository_signing_fingerprint_sha256": expected_signer,
        "apk_signer_fingerprints_sha256": sorted(signer_digests),
        "release_asset_digest_match": True,
        "signature_verified_by_apksigner": True,
        "package_and_version_match_catalog": True,
        "third_party_code_executed": False,
        "limitations": [
            "Static integrity and signer checks do not prove the APK is malware-free.",
            "The APK was not installed, loaded, or executed.",
            "Website search, chapter retrieval and image decoding require a separate live acceptance."
        ],
    }
    (args.output_dir / "COPY20_COPYMANGA_STATIC_PREFLIGHT.json").write_text(
        json.dumps(report, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    (args.output_dir / "COPY20_COPYMANGA_STATIC_PREFLIGHT.txt").write_text(
        "\n".join([
            "COPY20_COPYMANGA_STATIC_PREFLIGHT=PASS",
            "THIRD_PARTY_CODE_EXECUTED=NO",
            f"PACKAGE={PACKAGE}",
            f"VERSION={actual_version}",
            f"VERSION_CODE={actual_code}",
            f"EXTENSION_API={extension_api}",
            f"APK_SHA256={apk_sha256}",
            f"APK_SIZE_BYTES={apk_size}",
            f"REPOSITORY_SIGNER_SHA256={expected_signer}",
            "RELEASE_ASSET_DIGEST_MATCH=YES",
            "SIGNATURE_VERIFIED=YES",
            "CATALOG_MANIFEST_MATCH=YES",
            "NEXT_STAGE=EXPLICIT_OPT_IN_DISPOSABLE_EMULATOR_TEST",
        ]) + "\n",
        encoding="utf-8",
    )
    print(json.dumps(report, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
