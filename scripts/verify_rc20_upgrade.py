#!/usr/bin/env python3
"""Read-only APK identity and conservative upgrade checks. No ADB, signing or installation."""
import argparse
import hashlib
import json
import re
import subprocess
from pathlib import Path

PRODUCTION = "io.github.hgwdwi.tsubakireader"
PREVIEW = PRODUCTION + ".preview"

def parse_badging(output):
    match = re.search(r"(?m)^package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'", output)
    if not match:
        raise ValueError("APK package metadata not found")
    return {"package": match[1], "version_code": int(match[2]), "version_name": match[3]}

def parse_signers(output):
    # Build Tools versions differ in signer labels. Never treat a source stamp
    # or public-key digest as an APK signing certificate.
    legacy = re.compile(r"Signer #[0-9]+", re.IGNORECASE)
    scheme = re.compile(r"V[1234](?:\.[0-9]+)? Signer(?: #[0-9]+)?:?", re.IGNORECASE)
    ranged = re.compile(r"Signer \(minSdkVersion=[0-9]+(?: \(dev release=true\))?, maxSdkVersion=[0-9]+\)", re.IGNORECASE)
    values = []
    modern = False
    for line in output.splitlines():
        match = re.fullmatch(r"\s*(.*?) certificate SHA-256 digest:\s*(\S+)\s*", line, re.IGNORECASE)
        if not match:
            continue
        label, raw = match.groups()
        if label.lower() == "source stamp signer":
            continue
        if not (legacy.fullmatch(label) or scheme.fullmatch(label) or ranged.fullmatch(label)):
            raise ValueError("Unknown APK certificate label: " + label)
        if not legacy.fullmatch(label):
            modern = True
        value = raw.replace(":", "").lower()
        if not re.fullmatch("[0-9a-f]{64}", value):
            raise ValueError("Malformed APK signing certificate SHA-256")
        values.append(value)
    signers = sorted(set(values))
    if not signers:
        raise ValueError("APK signer certificate SHA-256 unavailable; apksigner output: " + output[:4000])
    if modern and len(signers) != 1:
        raise ValueError("Multiple scheme or SDK-dependent signers require explicit lineage review")
    return signers

def digest(path):
    result = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            result.update(block)
    return result.hexdigest()

def run(*command):
    result = subprocess.run(command, capture_output=True, text=True, timeout=120)
    if result.returncode:
        raise RuntimeError(Path(command[0]).name + " failed; APK not verified")
    return result.stdout

def inspect(path, aapt, apksigner):
    if not path.is_file():
        raise ValueError("APK file missing")
    data = parse_badging(run(aapt, "dump", "badging", str(path)))
    data["signers"] = parse_signers(run(apksigner, "verify", "--print-certs", str(path)))
    data["sha256"] = digest(path)
    return data

def compare(candidate, reference, expected_package, allow_equal):
    errors = []
    if candidate["package"] != expected_package or reference["package"] != expected_package:
        errors.append("Application ID mismatch")
    if candidate["signers"] != reference["signers"]:
        errors.append("Signer set mismatch (certificate rotation not evaluated)")
    if candidate["version_code"] < reference["version_code"]:
        errors.append("Candidate is a downgrade")
    if candidate["version_code"] == reference["version_code"] and not allow_equal:
        errors.append("Candidate versionCode must increase")
    return errors

def self_test():
    assert parse_badging("package: name='x.y' versionCode='84' versionName='1.2.0' platformBuildVersionName='x'") == {
        "package": "x.y", "version_code": 84, "version_name": "1.2.0"}
    a, b = "a" * 64, "b" * 64
    assert parse_signers(f"Signer #1 certificate SHA-256 digest: {a}\nSigner #2 certificate SHA-256 digest: {b}") == [a,b]
    assert parse_signers(f"V3.0 Signer: certificate SHA-256 digest: {a}\nV2 Signer: certificate SHA-256 digest: {a}\nSource Stamp Signer certificate SHA-256 digest: {b}") == [a]
    assert parse_signers(f"Signer (minSdkVersion=26, maxSdkVersion=2147483647) certificate SHA-256 digest: {a}") == [a]
    for invalid in (f"Source Stamp Signer certificate SHA-256 digest: {a}",
                    f"V3.0 Signer: certificate SHA-256 digest: {a}\nV2 Signer: certificate SHA-256 digest: {b}",
                    f"Unknown certificate SHA-256 digest: {a}",
                    f"Signer #1 public key SHA-256 digest: {a}"):
        try:
            parse_signers(invalid)
        except ValueError:
            pass
        else:
            raise AssertionError("Ambiguous or non-signing certificate accepted")
    ref = {"package": PREVIEW, "version_code": 84, "signers": [a]}
    good = dict(ref, version_code=85)
    assert not compare(good, ref, PREVIEW, False)
    assert compare(good, ref, PRODUCTION, False)
    assert compare(dict(good, signers=[b]), ref, PREVIEW, False)
    assert compare(dict(good, version_code=83), ref, PREVIEW, True)
    assert compare(ref, ref, PREVIEW, False)
    assert not compare(ref, ref, PREVIEW, True)
    for invalid in ("", "Signer #1 certificate SHA-256 digest: 123"):
        try:
            parse_signers(invalid)
        except ValueError:
            pass
        else:
            raise AssertionError("Invalid signer output accepted")
    print("PASS: APK metadata and conservative upgrade policy fixtures (no APK verified)")

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--candidate", type=Path)
    parser.add_argument("--reference", type=Path, help="Trusted previous APK or APK obtained from installed app")
    parser.add_argument("--channel", choices=("preview", "production"), default="preview")
    parser.add_argument("--allow-equal-preview-version", action="store_true")
    parser.add_argument("--aapt", default="aapt")
    parser.add_argument("--apksigner", default="apksigner")
    parser.add_argument("--out", type=Path, default=Path("build/rc20-upgrade-check.json"))
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return
    if not args.candidate or not args.reference:
        parser.error("Both candidate and trusted reference APK are required")
    if args.allow_equal_preview_version and args.channel != "preview":
        parser.error("Equal-version exception is for preview only")
    expected = PREVIEW if args.channel == "preview" else PRODUCTION
    report = {"schema": 1, "channel": args.channel, "expected_package": expected,
              "reference_operator_supplied": True, "installation_executed": False,
              "errors": []}
    try:
        report["candidate"] = inspect(args.candidate, args.aapt, args.apksigner)
        report["reference"] = inspect(args.reference, args.aapt, args.apksigner)
        report["errors"] = compare(report["candidate"], report["reference"], expected,
                                    args.allow_equal_preview_version)
    except (OSError, ValueError, RuntimeError, subprocess.TimeoutExpired) as exc:
        report["errors"].append(str(exc))
    report["metadata_compatible"] = not report["errors"]
    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(report, indent=2))
    raise SystemExit(bool(report["errors"]))

if __name__ == "__main__":
    main()
