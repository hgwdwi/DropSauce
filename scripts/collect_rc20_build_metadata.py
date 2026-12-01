#!/usr/bin/env python3
"""Collect exact-candidate Preview artifact metadata; no signing, publishing or install."""
import argparse
import json
import os
import re
import subprocess
from pathlib import Path
from verify_rc20_upgrade import inspect, run, PREVIEW, digest

root = Path(__file__).resolve().parents[1]

def git(*args):
    return subprocess.check_output(["git", *args], cwd=root, text=True).strip()

def validate_metadata(meta, expected_code, expected_name):
    if meta["package"] != PREVIEW:
        raise ValueError("Not the fork Preview application ID")
    if meta["version_code"] != expected_code or meta["version_name"] != expected_name:
        raise ValueError("Unexpected APK version")
    if not meta["signers"]:
        raise ValueError("No verified APK signer")

def self_test():
    meta = {"package":PREVIEW,"version_code":84,"version_name":"1.2.0","signers":["a"*64]}
    validate_metadata(meta,84,"1.2.0")
    for change in ({"package":"org.example.app"},{"version_code":83},{"version_name":"other"},{"signers":[]}):
        try:
            validate_metadata(dict(meta,**change),84,"1.2.0")
        except ValueError:
            pass
        else:
            raise AssertionError("Invalid metadata accepted")
    print("PASS: Preview metadata policy fixtures only")

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--commit")
    parser.add_argument("--apk",type=Path)
    parser.add_argument("--aapt")
    parser.add_argument("--apksigner")
    parser.add_argument("--expected-code",type=int,default=84)
    parser.add_argument("--expected-name",default="1.2.0")
    parser.add_argument("--self-test",action="store_true")
    args = parser.parse_args()
    if args.self_test:
        self_test()
        return
    if not args.commit or not re.fullmatch("[0-9a-f]{40}",args.commit):
        parser.error("Exact commit required")
    if not args.apk or not args.aapt or not args.apksigner:
        parser.error("APK and explicit Android Build Tools paths required")
    if git("rev-parse","HEAD") != args.commit:
        raise ValueError("Candidate checkout mismatch")
    if git("status","--porcelain","--untracked-files=no","--ignore-submodules=none"):
        raise ValueError("Tracked source changed during build")
    submodules = subprocess.check_output(["git","submodule","status","--recursive"],cwd=root,text=True).splitlines()
    if not submodules or any(line.startswith(("+","U")) for line in submodules):
        raise ValueError("Submodule checkout mismatch")
    if not any(re.match(r"^[0-9a-f]{40} app/src/main/cpp/libjxl(?: |$)",line.strip()) and not line.startswith("-") for line in submodules):
        raise ValueError("Required libjxl not initialized")
    # Status has one leading space for initialized exact gitlinks; '-' indicates unused optional dependency.
    required = ["app/src/main/cpp/libjxl/third_party/"+name for name in ("highway","brotli","skcms")]
    for path in required:
        if not any(line.startswith(" ") and len(line.split()) >= 2 and line.split()[1] == path for line in submodules):
            raise ValueError("Required native submodule not initialized: "+path)
    meta = inspect(args.apk,args.aapt,args.apksigner)
    validate_metadata(meta,args.expected_code,args.expected_name)
    badging = run(args.aapt,"dump","badging",str(args.apk))
    def sdk(key):
        match = re.search(r"(?m)^"+key+r":'([0-9]+)'",badging)
        if not match:
            raise ValueError("Missing "+key)
        return int(match[1])
    min_sdk,target_sdk = sdk("sdkVersion"),sdk("targetSdkVersion")
    if (min_sdk,target_sdk) != (26,37):
        raise ValueError("Unexpected SDK levels")
    if re.search(r"(?m)^application-debuggable\b",badging):
        raise ValueError("Preview unexpectedly debuggable")
    abi_line = re.search(r"(?m)^native-code:(.*)$",badging)
    abis = sorted(re.findall(r"'([^']+)'",abi_line[1])) if abi_line else []
    if not abis:
        raise ValueError("No native ABI metadata")
    wrapper = root / "gradle/wrapper/gradle-wrapper.properties"
    catalog = root / "gradle/libs.versions.toml"
    report = {"schema":1,"channel":"preview","commit":args.commit,
              "apk":dict(meta,filename=args.apk.name,bytes=args.apk.stat().st_size,
                         min_sdk=min_sdk,target_sdk=target_sdk,native_abis=abis,debuggable=False),
              "tracked_checkout_clean":True,"submodules":submodules,
              "inputs":{"gradle_wrapper_properties_sha256":digest(wrapper),"version_catalog_sha256":digest(catalog)},
              "runner":{"os":os.environ.get("RUNNER_OS"),"arch":os.environ.get("RUNNER_ARCH"),
                        "image_os":os.environ.get("ImageOS"),"image_version":os.environ.get("ImageVersion"),
                        "github_run_id":os.environ.get("GITHUB_RUN_ID"),"github_run_attempt":os.environ.get("GITHUB_RUN_ATTEMPT")},
              "tools":{"java_version":subprocess.check_output(["java","-version"],stderr=subprocess.STDOUT,text=True).strip(),
                       "gradle_version":subprocess.check_output(["./gradlew","--version"],cwd=root,text=True).strip(),
                       "aapt_version":run(args.aapt,"version"),"apksigner_version":run(args.apksigner,"version"),
                       "ndk":"28.2.13676358","cmake":"3.31.6"},
              "signature_verified":True,"trusted_production_signer_verified":False,
              "reproducible_bytes_proven":False,"installation_executed":False,"publication_authorized":False}
    output = args.apk.parent / "BUILD_METADATA.json"
    output.write_text(json.dumps(report,indent=2)+"\n",encoding="utf-8")
    print(json.dumps(report,indent=2))

if __name__ == "__main__":
    main()
