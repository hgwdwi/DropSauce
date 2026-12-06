#!/usr/bin/env python3
"""Locally re-sign an exact CI Preview APK using an operator-owned persistent key.

Never creates or exports keys, accepts passwords as arguments, installs APKs, or modifies
the original artifact. The output is a DERIVED APK, not the original CI artifact.
"""
import argparse
import json
import re
import subprocess
import tempfile
from pathlib import Path

from verify_rc20_upgrade import PREVIEW, compare, digest, inspect

HEX40 = re.compile(r"[0-9a-f]{40}")
HEX64 = re.compile(r"[0-9a-f]{64}")


def validate_manifest(artifact, commit, expected_hash):
    if not HEX40.fullmatch(commit) or not HEX64.fullmatch(expected_hash):
        raise ValueError("Require exact commit and independent SHA-256")
    if (artifact / "COMMIT.txt").read_text(encoding="utf-8-sig").strip() != commit:
        raise ValueError("CI commit mismatch")
    apks = list(artifact.glob("*.apk"))
    if len(apks) != 1 or not apks[0].is_file():
        raise ValueError("Expected one universal CI Preview APK")
    apk = apks[0]
    lines = (artifact / "SHA256SUMS.txt").read_text(encoding="utf-8-sig").splitlines()
    entries = []
    for line in lines:
        match = re.fullmatch(r"([0-9a-fA-F]{64})\s+\*?(.*)", line)
        if match and match.group(2) == apk.name:
            entries.append(match.group(1).lower())
    if entries != [expected_hash] or digest(apk) != expected_hash:
        raise ValueError("CI APK hash or checksum manifest mismatch")
    return apk


def validate_derived(original, derived, expected_signer, reference=None):
    if original["package"] != PREVIEW or derived["package"] != PREVIEW:
        raise ValueError("Only the Preview application ID is permitted")
    if (original["version_code"], original["version_name"]) != (derived["version_code"], derived["version_name"]):
        raise ValueError("APK version identity changed")
    if not HEX64.fullmatch(expected_signer) or derived["signers"] != [expected_signer]:
        raise ValueError("Local signer certificate does not match operator pin")
    if reference is not None:
        errors = compare(derived, reference, PREVIEW, True)
        if errors:
            raise ValueError("; ".join(errors))


def self_test():
    import hashlib
    with tempfile.TemporaryDirectory() as directory:
        root = Path(directory)
        commit = "a" * 40
        data = b"fixture-not-an-apk"
        hash_value = hashlib.sha256(data).hexdigest()
        apk = root / "fixture.apk"
        apk.write_bytes(data)
        (root / "COMMIT.txt").write_text(commit + "\n", encoding="utf-8")
        (root / "SHA256SUMS.txt").write_text(hash_value + "  fixture.apk\n", encoding="utf-8")
        assert validate_manifest(root, commit, hash_value) == apk
        def rejects(fn):
            try:
                fn()
            except ValueError:
                return
            raise AssertionError("Unsafe fixture accepted")
        rejects(lambda: validate_manifest(root, "b" * 40, hash_value))
        rejects(lambda: validate_manifest(root, commit, "b" * 64))
        apk.write_bytes(b"changed")
        rejects(lambda: validate_manifest(root, commit, hash_value))
        cert = "c" * 64
        original = {"package": PREVIEW, "version_code": 84, "version_name": "1.2.0", "signers": ["d" * 64]}
        derived = dict(original, signers=[cert])
        validate_derived(original, derived, cert, derived)
        rejects(lambda: validate_derived(original, derived, "d" * 64))
        rejects(lambda: validate_derived(original, dict(derived, package=PREVIEW.removesuffix(".preview")), cert))
        rejects(lambda: validate_derived(original, dict(derived, version_code=85), cert))
        rejects(lambda: validate_derived(original, derived, cert, dict(derived, version_code=85)))
        rejects(lambda: validate_derived(original, derived, cert, original))
    print("RC66_LOCAL_SIGNING_POLICY=PASS (fixtures only; no APK signed)")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--artifact", type=Path, help="Extracted CI artifact directory")
    parser.add_argument("--commit")
    parser.add_argument("--sha256")
    parser.add_argument("--keystore", type=Path)
    parser.add_argument("--alias")
    parser.add_argument("--expected-signer", help="Pinned SHA-256 of the local signing certificate")
    parser.add_argument("--reference", type=Path, help="Optional trusted prior locally signed Preview APK")
    parser.add_argument("--out", type=Path, help="New output directory (must not exist)")
    parser.add_argument("--aapt", default="aapt")
    parser.add_argument("--apksigner", default="apksigner")
    parser.add_argument("--self-test", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return
    if not all((args.artifact, args.commit, args.sha256, args.keystore, args.alias, args.expected_signer, args.out)):
        parser.error("artifact, commit, sha256, keystore, alias, expected-signer and out are required")
    try:
        expected_signer = args.expected_signer.replace(":", "").lower()
        if not HEX64.fullmatch(expected_signer):
            raise ValueError("Invalid local certificate pin")
        source = validate_manifest(args.artifact.resolve(), args.commit.lower(), args.sha256.lower())
        original = inspect(source, args.aapt, args.apksigner)
        if original["package"] != PREVIEW or original["sha256"] != args.sha256.lower():
            raise ValueError("Input must be the exact verified Preview APK")
        if not args.keystore.is_file():
            raise ValueError("Persistent local keystore must already exist")
        reference = inspect(args.reference.resolve(), args.aapt, args.apksigner) if args.reference else None
        if reference is not None and (reference["package"] != PREVIEW or reference["signers"] != [expected_signer]):
            raise ValueError("Trusted reference is not signed by the pinned Preview key")
        out = args.out.resolve()
        if out.exists():
            raise ValueError("Output directory already exists; refusing overwrite")
        out.parent.mkdir(parents=True, exist_ok=True)
        with tempfile.TemporaryDirectory(prefix="rc66-sign-", dir=out.parent) as directory:
            stage = Path(directory) / "derived"
            stage.mkdir()
            apk = stage / "DropSauce-preview-locally-signed.apk"
            # The SDK tool prompts for passwords directly; no password flags, logs or captured stdin.
            subprocess.run([args.apksigner, "sign", "--ks", str(args.keystore.resolve()),
                            "--ks-key-alias", args.alias, "--v4-signing-enabled", "false",
                            "--out", str(apk), str(source)], check=True)
            derived = inspect(apk, args.aapt, args.apksigner)
            validate_derived(original, derived, expected_signer, reference)
            if digest(source) != original["sha256"]:
                raise ValueError("CI artifact changed while signing")
            report = {"schema": 1, "type": "LOCAL_DERIVED_PREVIEW", "source_commit": args.commit.lower(),
                      "ci_original": original, "local_derived": derived,
                      "trusted_reference_checked": reference is not None, "reference": reference,
                      "installation_executed": False, "release_gate_pass": False}
            (stage / "LOCAL_SIGNING.json").write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
            if out.exists():
                raise ValueError("Output directory appeared during signing")
            stage.rename(out)
        print("LOCAL_SIGNING=PASS")
        print("DERIVED_APK=" + str(out / "DropSauce-preview-locally-signed.apk"))
        print("DERIVED_SHA256=" + derived["sha256"])
    except (ValueError, OSError, RuntimeError, subprocess.SubprocessError) as error:
        parser.exit(1, "Local signing stopped: " + str(error) + "\n")


if __name__ == "__main__":
    main()
