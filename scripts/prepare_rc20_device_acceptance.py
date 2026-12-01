#!/usr/bin/env python3
"""Validate extracted RC20 artifact and prepare a separate local acceptance matrix.
No install, ADB, device data collection, or automatic PASS assignment.
"""
import argparse
import json
import re
from pathlib import Path
from verify_rc20_upgrade import inspect, digest, PREVIEW

ROOT = Path(__file__).resolve().parents[1]
CANDIDATE = "0722dc050d0163518720092a648e03f6fcab3d0b"

def verify_bundle(directory, commit, aapt, apksigner):
    if not re.fullmatch("[0-9a-f]{40}", commit):
        raise ValueError("Full candidate SHA required")
    apk_name = f"DropSauce-RC20-preview-{commit[:12]}.apk"
    expected = {apk_name, "BUILD_METADATA.json", "COMMIT.txt", "RUNTIME_DEPENDENCIES.txt"}
    manifest = directory / "SHA256SUMS.txt"
    hashes = {}
    for line in manifest.read_text(encoding="utf-8").splitlines():
        match = re.fullmatch(r"([0-9a-fA-F]{64}) [ *]([A-Za-z0-9_.-]+)", line)
        if not match or match[2] in hashes or match[2] not in expected:
            raise ValueError("Invalid or unexpected checksum entry")
        hashes[match[2]] = match[1].lower()
    if set(hashes) != expected:
        raise ValueError("Missing checksum entries")
    for name, wanted in hashes.items():
        path = directory / name
        if not path.is_file() or path.is_symlink() or digest(path) != wanted:
            raise ValueError("Artifact checksum mismatch: " + name)
    if (directory / "COMMIT.txt").read_text(encoding="utf-8").strip() != commit:
        raise ValueError("Commit mismatch")
    metadata = json.loads((directory / "BUILD_METADATA.json").read_text(encoding="utf-8"))
    if metadata.get("commit") != commit or metadata.get("channel") != "preview":
        raise ValueError("Metadata candidate mismatch")
    apk = metadata["apk"]
    actual = inspect(directory / apk_name, aapt, apksigner)
    for key in ("package", "version_code", "version_name", "sha256", "signers"):
        if actual[key] != apk.get(key):
            raise ValueError("Actual APK metadata mismatch: " + key)
    if actual["package"] != PREVIEW or actual["version_code"] != 84 or actual["version_name"] != "1.2.0":
        raise ValueError("Unexpected RC20 identity")
    if apk.get("filename") != apk_name or apk.get("bytes") != (directory / apk_name).stat().st_size:
        raise ValueError("APK filename or size mismatch")
    return {"candidate":commit, "artifact_checksums_verified":True, "actual_apk":actual,
            "trusted_production_signer_verified":False, "device_installation_executed":False,
            "publication_authorized":False}

def prepare_matrix(commit):
    original = json.loads((ROOT / "qa/rc19_acceptance_matrix.json").read_text(encoding="utf-8"))
    original["candidate_commit"] = commit
    original["note"] = "RC20 local evidence worksheet; no test result inferred from preparation."
    for case in original["cases"]:
        case["scenario"] = case["scenario"].replace("→RC19", "→RC20").replace("RC17/RC18/RC19", "RC17/RC18/RC19/RC20")
        case["status"] = "NOT_RUN"
        case["evidence"] = []
    return original

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--bundle",type=Path,required=True,help="Extracted Actions artifact folder")
    parser.add_argument("--aapt",required=True)
    parser.add_argument("--apksigner",required=True)
    parser.add_argument("--out",type=Path,required=True,help="New local output directory")
    parser.add_argument("--commit",default=CANDIDATE)
    args = parser.parse_args()
    if args.commit != CANDIDATE:
        parser.error("This worksheet is pinned to the frozen RC20 candidate; update via reviewed QA revision for another SHA")
    report = verify_bundle(args.bundle,args.commit,args.aapt,args.apksigner)
    args.out.mkdir(parents=True,exist_ok=False)
    (args.out/"artifact-verification.json").write_text(json.dumps(report,indent=2)+"\n",encoding="utf-8")
    matrix = prepare_matrix(args.commit)
    (args.out/"acceptance-matrix.json").write_text(json.dumps(matrix,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
    print(json.dumps(report,indent=2))
    print("40 cases prepared, all NOT_RUN. Artifact integrity is not device or production acceptance.")

if __name__ == "__main__":
    main()
