#!/usr/bin/env python3
"""Fail-closed release candidate audit for Tsubaki Reader Next.

Only reads GitHub Actions metadata and raw artifact ZIPs. Does not install,
execute, sign, publish, merge, upload or extract an APK. A ready result is only
for the exact candidate with both successful device matrices.
"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import subprocess
import sys
import tempfile
import zipfile

CI_WORKFLOW = ".github/workflows/tsubaki-reader-next.yml"
API36_WORKFLOW = ".github/workflows/manga-android16-acceptance.yml"
APP_ID = "io.github.hgwdwi.tsubakireader.next"
GODA_PIN = "9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2"
COPY20_PIN = "896d1ca35175c42baf61b1a157e4354df9568beed4ccc82a03762d1167005e79"
ARTIFACTS = {
    "build": ("ci", "tsubaki-reader-next-v0.6.1-debug", "android"),
    "goda": ("ci", "tsubaki-next-goda-static-preflight", "mihon-apk-preflight"),
    "copy20": ("ci", "tsubaki-next-copy20-static-preflight", "mihon-apk-preflight"),
    "api35": ("ci", "tsubaki-next-v0.6.1-android-acceptance", "emulator-acceptance"),
    "api36": ("api36", "tsubaki-next-android16-api36-acceptance", "emulator-acceptance"),
}
JOBS = {"ci": {"android", "mihon-apk-preflight", "emulator-acceptance"},
        "api36": {"emulator-acceptance"}}
EXIT_KEYS = {
    "PREFLIGHT_BUILD_EXIT", "OVERALL_EXIT",
    "MangaDeviceFixtureTest_EXIT", "MihonSourcePersistenceDeviceTest_EXIT", "MihonExecutionPolicyDeviceTest_EXIT",
    "LegadoRuleAndroidCompatibilityTest_EXIT", "MangaReaderStoreTest_EXIT", "MangaPageLoadSchedulerTest_EXIT",
    "MangaImageDecoderTest_EXIT", "MangaOfflineChapterStoreTest_EXIT", "MangaReaderUiTest_EXIT",
    "MangaProcessDeathPair_EXIT", "BrowseResultCardsUiTest_EXIT", "MihonHomeNavigationUiTest_EXIT",
    "BuiltInNovelSourceUiTest_EXIT", "MihonExtensionCatalogUiTest_EXIT", "MihonCopy20ExtensionCatalogLiveTest_EXIT",
    "MihonExtensionApkPreparationUiTest_EXIT", "MangaDiscoveryControlsUiTest_EXIT", "MangaChapterListControlsUiTest_EXIT",
    "LibraryDatabaseTest_EXIT", "MangaLiveNetworkTest_EXIT", "NativeMangaMainActivityLiveTest_EXIT",
    "GoDaNativeLiveTest_EXIT", "DumanwuNativeLiveTest_EXIT", "ShenshiNativeLiveTest_EXIT",
    "GoDaNativeMainActivityLiveTest_EXIT", "NovelCatalogLiveTest_EXIT",
}
BENCHMARKS = {"MANGA_READER_PERF", "MANGA_READER_FLICK_PERF", "MANGA_READER_BOUNDARY_PERF"}
MAX_ZIP_BYTES = 512 * 1024 * 1024
MAX_APK_BYTES = 200 * 1024 * 1024


def require(condition, message):
    if not condition:
        raise ValueError(message)


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def digest_file(path: Path) -> str:
    require(0 < path.stat().st_size <= MAX_ZIP_BYTES, "artifact archive size out of bounds")
    hasher = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            hasher.update(chunk)
    return hasher.hexdigest()


def hex_sha(value, length=64) -> bool:
    return isinstance(value, str) and re.fullmatch("[0-9a-f]{" + str(length) + "}", value) is not None


def member(z: zipfile.ZipFile, suffix: str, max_bytes=4 * 1024 * 1024) -> bytes:
    matches = [i for i in z.infolist() if not i.is_dir() and
               (i.filename == suffix or i.filename.endswith("/" + suffix))]
    require(len(matches) == 1, f"expected exactly one archive member {suffix}, found {len(matches)}")
    info = matches[0]
    path = PurePosixPath(info.filename)
    require(not path.is_absolute() and ".." not in path.parts and "\\" not in info.filename,
            "unsafe artifact member path")
    require(0 < info.file_size <= max_bytes, f"archive member {suffix} size out of bounds")
    return z.read(info)


def key_values(data: bytes) -> dict:
    result = {}
    for line in data.decode("utf-8").splitlines():
        match = re.fullmatch(r"([A-Za-z0-9_]+)=(.*)", line)
        if not match:
            continue
        key, value = match.groups()
        require(key not in result, "duplicate result/manifest key " + key)
        result[key] = value
    return result


def read_build(z: zipfile.ZipFile, run: dict) -> dict:
    manifest = key_values(member(z, "BUILD-MANIFEST.txt"))
    require(manifest.get("APPLICATION_ID") == APP_ID, "wrong application ID")
    version = manifest.get("VERSION_NAME")
    require(version == "0.6.1" and manifest.get("VERSION_CODE") == "14", "unexpected candidate app version")
    require(hex_sha(manifest.get("GIT_SHA"), 40), "missing exact checkout Git SHA")
    require(manifest.get("CI_RUN_ID") == str(run["id"]), "build manifest run ID mismatch")
    filename = f"TsubakiReaderNext-v{version}-debug.apk"
    apk = member(z, filename, MAX_APK_BYTES)
    checksum = member(z, "SHA256SUMS.txt").decode("utf-8").strip()
    match = re.fullmatch(r"([0-9a-f]{64}) [ *]" + re.escape(filename), checksum)
    require(match is not None and sha256(apk) == match.group(1), "build APK SHA-256 mismatch")
    require(apk.startswith(b"PK\x03\x04"), "APK is not a ZIP-format archive")
    return {"git_sha": manifest["GIT_SHA"], "run_id": run["id"], "version": version,
            "version_code": int(manifest["VERSION_CODE"]), "filename": filename,
            "apk_sha256": sha256(apk), "apk_size_bytes": len(apk)}


def read_static(z: zipfile.ZipFile, kind: str) -> dict:
    goda = kind == "goda"
    report_name = "GODA_APK_STATIC_PREFLIGHT.json" if goda else "COPY20_COPYMANGA_STATIC_PREFLIGHT.json"
    pkg = "eu.kanade.tachiyomi.extension.zh.baozimhorg" if goda else "eu.kanade.tachiyomi.extension.zh.copymanga"
    pin = GODA_PIN if goda else COPY20_PIN
    report = json.loads(member(z, report_name))
    require(report.get("status") == "PASS_STATIC_PREFLIGHT_ONLY", "static verification did not pass")
    require(report.get("catalog_package") == pkg, "wrong extension package")
    require(report.get("repository_signing_fingerprint_sha256") == pin and
            report.get("apk_signer_fingerprints_sha256") == [pin], "extension signer does not match existing pin")
    for flag in ("signature_verified_by_apksigner", "package_and_version_match_catalog", "release_asset_digest_match"):
        require(report.get(flag) is True, "missing required static verification flag " + flag)
    require(report.get("third_party_code_executed") is False and report.get("executed") is False,
            "expected static-only, non-executing evidence")
    if goda:
        require(report.get("catalog_signer_matches_pinned_fingerprint") is True and
                report.get("release_asset_sha256") == report.get("apk_sha256") and
                report.get("release_asset_size_bytes") == report.get("apk_size_bytes"),
                "missing modern GoDa release/pin evidence")
    entries = [i for i in z.infolist() if not i.is_dir() and i.filename.endswith(".apk")]
    require(len(entries) == 1, "expected exactly one static APK in artifact")
    data = member(z, entries[0].filename, MAX_APK_BYTES)
    require(sha256(data) == report.get("apk_sha256") and len(data) == report.get("apk_size_bytes"),
            "static evidence does not match archived APK bytes")
    return {"package": pkg, "version": report.get("extension_version", report.get("version")),
            "apk_sha256": report["apk_sha256"], "signer": pin, "executed": False}


def read_acceptance(z: zipfile.ZipFile, run: dict, api: int) -> dict:
    result = key_values(member(z, "acceptance/RESULT.txt"))
    require(EXIT_KEYS <= result.keys(), "incomplete acceptance matrix: " + ", ".join(sorted(EXIT_KEYS - result.keys())))
    failed = sorted(k for k in EXIT_KEYS if result[k] != "0")
    require(not failed, "non-passing matrix gates: " + ", ".join(failed))
    require(result.get("MANGA_OS_FORCE_STOP_TERMINATION", "").startswith("PASS ") and
            result.get("MANGA_OS_FORCE_STOP_RESTORE") == "PASS page=2/3 mode=LTR offline=YES",
            "force-stop restore evidence absent or failed")
    pair = member(z, "MangaProcessDeathPair/runner.log").decode("utf-8")
    require("MANGA_PROCESS_DEATH_PAIR_TESTS=9/9_PASS" in pair.splitlines(), "nine-case process-death gate missing")
    shenshi = result.get("SHENSHI_RUNTIME_ACCEPTANCE")
    require(shenshi in {"PASS", "BLOCKED_EXTERNAL"}, "unexpected Shenshi live result")
    perf = json.loads(member(z, "MangaReaderUiTest/reader-performance.json"))
    require(perf.get("schema_version") == 1 and perf.get("status") == "PASS_READER_SUITE_AND_BENCHMARKS" and
            perf.get("suite_passed") is True and perf.get("benchmarks_passed") is True,
            "reader performance/coverage gate not passed")
    count = perf.get("distinct_test_count")
    require(type(count) is int and count >= 20 and perf.get("passed_test_count") == count,
            "reader test coverage below P47 gate")
    provenance = perf.get("provenance", {})
    require(provenance.get("github_run_id") == str(run["id"]) and
            provenance.get("github_run_attempt") == str(run["run_attempt"]) and
            hex_sha(provenance.get("github_sha"), 40), "performance evidence run/checkout mismatch")
    benchmarks = perf.get("benchmarks", {})
    require(set(benchmarks) == BENCHMARKS, "missing required benchmark record")
    for marker, record in benchmarks.items():
        require(record.get("passed") is True and record.get("metrics", {}).get("api") == api,
                f"benchmark {marker} missing or wrong device API")
    return {"api": api, "git_sha": provenance["github_sha"], "run_id": run["id"],
            "passed_reader_cases": count, "shenshi_runtime": shenshi, "benchmarks": benchmarks}


def status_snapshot(snapshot: dict, artifact_dir: Path) -> dict:
    errors, pending, checks = [], [], {}
    repo = snapshot.get("repository")
    head = snapshot.get("expected_head_sha")
    require(isinstance(repo, str) and re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repo),
            "invalid repository")
    require(hex_sha(head, 40), "expected head SHA must be a full lowercase SHA")
    run_data = snapshot.get("runs", {})
    runs = {}
    job_states = {}
    for kind, workflow in (("ci", CI_WORKFLOW), ("api36", API36_WORKFLOW)):
        source = run_data.get(kind, {})
        run = source.get("run", {})
        runs[kind] = run
        if (run.get("path") != workflow or run.get("head_sha") != head or
                run.get("repository", {}).get("full_name") != repo or not isinstance(run.get("id"), int)):
            errors.append(kind + ": workflow repository/path/head mismatch")
            continue
        # Artifact IDs are tied to a run; for reruns old artifacts may coexist.
        # Require fresh single-attempt workflows rather than silently mixing attempts.
        if run.get("run_attempt") != 1:
            errors.append(kind + ": use a fresh first-attempt workflow to avoid stale artifacts")
        if run.get("status") == "completed":
            if run.get("conclusion") != "success":
                errors.append(kind + ": completed workflow did not succeed")
        else:
            pending.append(kind + ": workflow not completed")
        jobs = source.get("jobs", [])
        states = {}
        for name in sorted(JOBS[kind]):
            matches = [job for job in jobs if job.get("name") == name]
            if len(matches) != 1:
                (errors if run.get("status") == "completed" or len(matches) > 1 else pending).append(
                    kind + ": missing/duplicate job " + name)
                states[name] = "unknown"
            else:
                job = matches[0]
                if job.get("status") == "completed":
                    states[name] = job.get("conclusion")
                    if states[name] != "success":
                        errors.append(kind + ": job " + name + " " + str(states[name]))
                else:
                    states[name] = "pending"
                    pending.append(kind + ": job " + name + " pending")
        job_states[kind] = states
    if runs["ci"].get("id") == runs["api36"].get("id"):
        errors.append("CI and API36 must be distinct runs")

    for key, (kind, name, job_name) in ARTIFACTS.items():
        source = run_data.get(kind, {})
        run = runs[kind]
        matches = [a for a in source.get("artifacts", []) if a.get("name") == name]
        if not matches:
            message = key + ": artifact not available"
            (errors if run.get("status") == "completed" or
             job_states.get(kind, {}).get(job_name) == "success" else pending).append(message)
            continue
        if len(matches) != 1:
            errors.append(key + ": ambiguous duplicate artifact name")
            continue
        artifact = matches[0]
        try:
            ident = artifact.get("id")
            require(type(ident) is int and ident > 0, "invalid artifact ID")
            require(artifact.get("expired") is False, "expired artifact")
            anchor = artifact.get("workflow_run", {})
            require(anchor.get("id") == run.get("id") and anchor.get("head_sha") == head,
                    "artifact belongs to a different run/head")
            expected = artifact.get("digest", "")
            require(isinstance(expected, str) and expected.startswith("sha256:") and hex_sha(expected[7:]),
                    "missing GitHub artifact archive digest")
            path = artifact_dir / f"{ident}.zip"
            if not path.is_file():
                pending.append(key + ": archive not downloaded (" + str(ident) + ")")
                continue
            require(digest_file(path) == expected[7:], "artifact archive digest mismatch")
            with zipfile.ZipFile(path) as z:
                if key == "build":
                    detail = read_build(z, run)
                elif key in {"goda", "copy20"}:
                    detail = read_static(z, key)
                else:
                    detail = read_acceptance(z, run, 35 if key == "api35" else 36)
            checks[key] = {"artifact_id": ident, "archive_sha256": expected[7:], **detail}
        except (ValueError, KeyError, TypeError, AttributeError, OSError, zipfile.BadZipFile, RuntimeError) as error:
            errors.append(key + ": " + str(error))
    checked_sha = checks.get("build", {}).get("git_sha")
    if checked_sha:
        for key in ("api35", "api36"):
            if key in checks and checks[key]["git_sha"] != checked_sha:
                errors.append(key + ": compiled APK and device evidence refer to different checkout commits")
    result = "BLOCKED" if errors else "WAITING" if pending or len(checks) != len(ARTIFACTS) else "READY_DEBUG_CANDIDATE"
    return {"schema_version": 1, "status": result, "repository": repo, "expected_head_sha": head,
            "job_states": job_states, "checks": checks, "errors": errors, "pending": pending,
            "limitations": [
                "Requires authentic GitHub API metadata; offline snapshot is not a signed attestation.",
                "Ready means a verified debug candidate only, not a production release or store signing.",
                "Static extension evidence does not prove extensions malware-free or execute third-party code.",
                "Shenshi BLOCKED_EXTERNAL is an explicitly recorded disabled-source exception, not a live pass.",
            ]}


def gh_json(path: str) -> dict:
    return json.loads(subprocess.run(["gh", "api", path], check=True, capture_output=True).stdout)


def collect(repo: str, head: str, ci_id: int, api36_id: int, directory: Path) -> dict:
    require(re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repo), "invalid repository")
    require(hex_sha(head, 40), "invalid expected head")
    directory.mkdir(parents=True, exist_ok=True)
    snapshot = {"repository": repo, "expected_head_sha": head, "runs": {}}
    for kind, run_id in (("ci", ci_id), ("api36", api36_id)):
        base = f"repos/{repo}/actions/runs/{run_id}"
        run = gh_json(base)
        require(run.get("head_sha") == head and run.get("repository", {}).get("full_name") == repo,
                "requested run belongs to another head/repository")
        jobs = gh_json(base + "/jobs?filter=latest&per_page=100")
        arts = gh_json(base + "/artifacts?per_page=100")
        require(jobs.get("total_count", 0) <= 100 and arts.get("total_count", 0) <= 100,
                "pagination needed; refusing incomplete metadata")
        snapshot["runs"][kind] = {"run": run, "jobs": jobs["jobs"], "artifacts": arts["artifacts"]}
        allowed_names = {name for k, name, _ in ARTIFACTS.values() if k == kind}
        for artifact in arts["artifacts"]:
            if artifact.get("name") not in allowed_names or artifact.get("expired") is not False:
                continue
            ident = artifact["id"]
            require(type(ident) is int and ident > 0, "invalid artifact ID")
            digest = artifact.get("digest", "")
            require(digest.startswith("sha256:") and hex_sha(digest[7:]), "missing artifact digest")
            target = directory / f"{ident}.zip"
            if target.is_file() and digest_file(target) == digest[7:]:
                continue
            # Preserve raw archive bytes, not a ZIP reconstructed after extraction.
            require(type(artifact.get("size_in_bytes")) is int and
                    0 < artifact["size_in_bytes"] <= MAX_ZIP_BYTES, "artifact size out of bounds")
            tmp = tempfile.NamedTemporaryFile(dir=directory, delete=False)
            temp_path = Path(tmp.name)
            try:
                with tmp:
                    subprocess.run(["gh", "api", f"repos/{repo}/actions/artifacts/{ident}/zip"],
                                   check=True, stdout=tmp)
                require(digest_file(temp_path) == digest[7:], "downloaded archive digest mismatch")
                temp_path.replace(target)
            except BaseException:
                temp_path.unlink(missing_ok=True)
                raise
    return snapshot


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    fetch = sub.add_parser("collect", help="Collect authentic metadata/artifacts using authenticated gh CLI")
    fetch.add_argument("--repo", required=True)
    fetch.add_argument("--head", required=True)
    fetch.add_argument("--ci-run", required=True, type=int)
    fetch.add_argument("--api36-run", required=True, type=int)
    fetch.add_argument("--artifact-dir", required=True, type=Path)
    fetch.add_argument("--snapshot", required=True, type=Path)
    audit = sub.add_parser("audit", help="Check a local metadata snapshot and raw artifact ZIPs")
    audit.add_argument("--snapshot", required=True, type=Path)
    audit.add_argument("--artifact-dir", required=True, type=Path)
    audit.add_argument("--report", required=True, type=Path)
    args = parser.parse_args()
    if args.command == "collect":
        result = collect(args.repo, args.head, args.ci_run, args.api36_run, args.artifact_dir)
        destination = args.snapshot
        code = 0
    else:
        result = status_snapshot(json.loads(args.snapshot.read_text()), args.artifact_dir)
        destination = args.report
        code = 0 if result["status"] == "READY_DEBUG_CANDIDATE" else 1
        print("RELEASE_CANDIDATE=" + result["status"])
    destination.parent.mkdir(parents=True, exist_ok=True)
    destination.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    return code


if __name__ == "__main__":
    sys.exit(main())
