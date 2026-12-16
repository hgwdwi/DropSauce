#!/usr/bin/env python3
"""Sign an exact audited debug candidate with a protected test identity.
No key generation, production release, actual installation or migration.
"""
import argparse
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import zipfile

import verify_reader_candidate as gate
from verify_apk_upgrade import parse_badging, parse_signers

SECRET_NAMES = ("TSUBAKI_TEST_KEYSTORE_B64", "TSUBAKI_TEST_STORE_PASSWORD",
                "TSUBAKI_TEST_KEY_PASSWORD")
PIN = "TSUBAKI_TEST_SIGNER_SHA256"
ALIAS = "TSUBAKI_TEST_KEY_ALIAS"
OUTPUT_NAME = "TsubakiReaderNext-v0.6.1-stable-test.apk"


def validate_credentials(env):
    for name in (*SECRET_NAMES, PIN, ALIAS):
        gate.require(bool(env.get(name)), "required protected signing configuration is missing: " + name)
    pin = env[PIN].lower()
    gate.require(gate.hex_sha(pin), "expected signer fingerprint must be 64 hex characters")
    gate.require(re.fullmatch(r"[A-Za-z0-9_.-]{1,100}", env[ALIAS]) is not None, "invalid key alias")
    gate.require(len(env[SECRET_NAMES[0]]) <= 48 * 1024, "encoded keystore exceeds protected secret size limit")
    try:
        key = base64.b64decode(env[SECRET_NAMES[0]], validate=True)
    except (ValueError, TypeError):
        raise ValueError("invalid encoded keystore") from None
    gate.require(0 < len(key) <= 36 * 1024, "keystore size out of bounds")
    return pin, key


def public_env(env):
    return {k: v for k, v in env.items() if k not in SECRET_NAMES}


def command(args, env):
    try:
        r = subprocess.run(args, env=env, capture_output=True, text=True, timeout=180)
    except (OSError, subprocess.SubprocessError):
        raise ValueError("unable to run " + Path(args[0]).name) from None
    # Do not expose arbitrary tool output from a credential-bearing command.
    gate.require(r.returncode == 0, Path(args[0]).name + " failed")
    return r.stdout


def load_candidate(report, artifact_dir, expected_repo, expected_head):
    gate.require(report.get("status") == "READY_DEBUG_CANDIDATE", "candidate is not accepted")
    gate.require(not report.get("errors") and not report.get("pending"), "candidate still has errors or pending evidence")
    gate.require(report.get("repository") == expected_repo and report.get("expected_head_sha") == expected_head
                 and gate.hex_sha(expected_head, 40), "audit identity mismatch")
    checks = report.get("checks", {})
    gate.require(set(checks) == set(gate.ARTIFACTS), "audit is missing required artifacts")
    build = checks["build"]
    ident = build["artifact_id"]
    gate.require(type(ident) is int and ident > 0, "invalid build artifact ID")
    gate.require(gate.hex_sha(build.get("archive_sha256")) and gate.hex_sha(build.get("apk_sha256"))
                 and gate.hex_sha(build.get("git_sha"), 40), "invalid audit build provenance")
    archive = artifact_dir / f"{ident}.zip"
    gate.require(gate.digest_file(archive) == build["archive_sha256"], "build archive digest changed")
    with zipfile.ZipFile(archive) as z:
        reread = gate.read_build(z, {"id": build["run_id"]})
        gate.require(all(build.get(k) == v for k, v in reread.items()), "build metadata changed")
        apk = gate.member(z, reread["filename"], gate.MAX_APK_BYTES)
    gate.require(hashlib.sha256(apk).hexdigest() == build["apk_sha256"], "APK checksum changed")
    return build, apk


def signing(apk, build, env, output, apksigner, aapt, zipalign):
    pin, key = validate_credentials(env)
    gate.require(not output.exists(), "output already exists; refuse overwrite")
    safe = public_env(env)
    secrets = dict(safe)
    secrets.update({name: env[name] for name in SECRET_NAMES[1:]})
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="tsubaki-sign-", dir=output.parent) as temp:
        root = Path(temp)
        source = root / "source.apk"
        source.write_bytes(apk)
        stage = root / "verified-output"
        stage.mkdir()
        dest = stage / OUTPUT_NAME
        keystore = root / "signing.p12"
        fd = os.open(keystore, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
        with os.fdopen(fd, "wb") as stream:
            stream.write(key)
        try:
            before_text = command([aapt, "dump", "badging", str(source)], safe)
            before = parse_badging(before_text)
            gate.require(before == {"package": gate.APP_ID, "version_code": build["version_code"],
                                    "version_name": build["version"]}, "unsigned candidate identity mismatch")
            gate.require("application-debuggable" in before_text.splitlines(), "candidate must be debug-only")
            command([apksigner, "verify", "--verbose", "--print-certs", str(source)], safe)
            command([zipalign, "-c", "4", str(source)], safe)
            command([apksigner, "sign", "--ks", str(keystore), "--ks-type", "PKCS12",
                     "--ks-key-alias", env[ALIAS],
                     "--ks-pass", "env:" + SECRET_NAMES[1],
                     "--key-pass", "env:" + SECRET_NAMES[2],
                     "--out", str(dest), str(source)], secrets)
            # No private material is needed for verification.
            keystore.unlink()
            signer_text = command([apksigner, "verify", "--verbose", "--print-certs", str(dest)], safe)
            gate.require(parse_signers(signer_text) == [pin], "signed APK certificate does not match the protected pin")
            after_text = command([aapt, "dump", "badging", str(dest)], safe)
            gate.require(parse_badging(after_text) == before and
                         "application-debuggable" in after_text.splitlines(), "signed APK identity/debug status changed")
            command([zipalign, "-c", "4", str(dest)], safe)
            signed_hash = gate.digest_file(dest)
            provenance = {
                "status": "SIGNED_TEST_ARTIFACT_ONLY", "source": build,
                "signed_apk_sha256": signed_hash, "signed_apk_size_bytes": dest.stat().st_size,
                "signer_sha256": pin, "package": before["package"], "version_code": before["version_code"],
                "upgrade_tested": False, "device_acceptance_on_resigned_artifact": False,
                "production_release": False,
            }
            (stage / "SIGNING-MANIFEST.json").write_text(json.dumps(provenance, indent=2) + "\n")
            (stage / "SHA256SUMS.txt").write_text(signed_hash + "  " + OUTPUT_NAME + "\n")
            # Only verified APK and public evidence are exposed to the upload step.
            stage.rename(output)
        finally:
            keystore.unlink(missing_ok=True)
    return provenance


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--report", required=True, type=Path)
    p.add_argument("--artifact-dir", required=True, type=Path)
    p.add_argument("--repository", required=True)
    p.add_argument("--head", required=True)
    p.add_argument("--output", required=True, type=Path)
    p.add_argument("--apksigner", required=True)
    p.add_argument("--aapt", required=True)
    p.add_argument("--zipalign", required=True)
    a = p.parse_args()
    try:
        build, apk = load_candidate(json.loads(a.report.read_text()), a.artifact_dir, a.repository, a.head)
        result = signing(apk, build, dict(os.environ), a.output, a.apksigner, a.aapt, a.zipalign)
    except (ValueError, KeyError, TypeError, OSError, zipfile.BadZipFile) as exc:
        # Error messages are restricted at subprocess boundaries; never print credentials.
        print("SIGNING_BLOCKED: " + str(exc), file=sys.stderr)
        return 1
    print(result["status"])
    return 0


if __name__ == "__main__":
    sys.exit(main())
