#!/usr/bin/env python3
"""Conservative APK upgrade *preflight*, using the official SDK Build Tools.

Does not install, execute, re-sign, publish, or touch application data.
No claimed certificate-rotation support: require exact signer continuity.
"""
import argparse
import json
from pathlib import Path
import re
import subprocess
import sys


def parse_signers(output):
    matches = re.findall(
        r"^Signer #([1-9][0-9]*) certificate SHA-256 digest: ([a-fA-F0-9]{64})\s*$",
        output, re.MULTILINE)
    if not matches:
        raise ValueError("no APK signer certificate digest in apksigner output")
    indices = [int(index) for index, _ in matches]
    digests = [digest.lower() for _, digest in matches]
    if len(set(indices)) != len(indices) or len(set(digests)) != len(digests):
        raise ValueError("duplicate signer index or certificate digest")
    if sorted(indices) != list(range(1, len(indices) + 1)):
        raise ValueError("non-contiguous signer indices")
    return sorted(digests)


def parse_badging(output):
    matches = re.findall(
        r"^package: name='([a-zA-Z0-9_.]+)' versionCode='([0-9]+)' versionName='([^'\r\n]*)'",
        output, re.MULTILINE)
    if len(matches) != 1:
        raise ValueError("missing or ambiguous package in aapt output")
    name, code, version = matches[0]
    # The current app has no versionCodeMajor. Reject it instead of comparing
    # the low 32-bit version code alone.
    if re.search(r"\bversionCodeMajor=", output):
        raise ValueError("versionCodeMajor not supported by this preflight")
    return {"package": name, "version_code": int(code), "version_name": version}


def run(command):
    result = subprocess.run(command, capture_output=True, text=True, timeout=90)
    if result.returncode:
        raise ValueError(f"{Path(command[0]).name} failed (exit {result.returncode})")
    return result.stdout


def inspect(apk, apksigner, aapt):
    apk = Path(apk).resolve(strict=True)
    if not apk.is_file():
        raise ValueError("APK input must be a regular file")
    signers = parse_signers(run([apksigner, "verify", "--verbose", "--print-certs", str(apk)]))
    meta = parse_badging(run([aapt, "dump", "badging", str(apk)]))
    return dict(meta, signers=signers)


def assess(previous, candidate, expected_package):
    result = {"previous": previous, "candidate": candidate, "reasons": []}
    if previous["package"] != expected_package or candidate["package"] != expected_package:
        result["reasons"].append("PACKAGE_MISMATCH")
    if previous["signers"] != candidate["signers"]:
        result["reasons"].append("SIGNER_MISMATCH")
    if candidate["version_code"] < previous["version_code"]:
        result["reasons"].append("VERSION_DOWNGRADE")
    result["status"] = "BLOCKED_UPGRADE" if result["reasons"] else "STATIC_UPGRADE_COMPATIBLE"
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--previous", required=True)
    parser.add_argument("--candidate", required=True)
    parser.add_argument("--package", default="io.github.hgwdwi.tsubakireader.next")
    parser.add_argument("--apksigner", default="apksigner")
    parser.add_argument("--aapt", default="aapt")
    args = parser.parse_args()
    try:
        result = assess(inspect(args.previous, args.apksigner, args.aapt),
                        inspect(args.candidate, args.apksigner, args.aapt), args.package)
    except (OSError, ValueError, subprocess.SubprocessError) as exc:
        print(json.dumps({"status": "BLOCKED_INSPECTION", "error": str(exc)}, indent=2))
        return 2
    print(json.dumps(result, indent=2))
    return 0 if result["status"] == "STATIC_UPGRADE_COMPATIBLE" else 1


if __name__ == "__main__":
    sys.exit(main())
