#!/usr/bin/env python3
"""Offline release gate fixtures: synthetic ZIP bytes, never install any APK."""
from __future__ import annotations
import copy
import json
from pathlib import Path
import tempfile
import unittest
import zipfile

import verify_reader_candidate as gate

HEAD = "1" * 40
CHECKOUT = "2" * 40
REPO = "hgwdwi/DropSauce"
APK = b"PK\x03\x04synthetic debug APK payload"
EXT = b"synthetic static extension bytes"


class CandidateGateTests(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.dir = Path(tmp.name)
        self.snapshot = {"repository": REPO, "expected_head_sha": HEAD, "runs": {}}
        for label, workflow, ident in (("ci", gate.CI_WORKFLOW, 101), ("api36", gate.API36_WORKFLOW, 102)):
            self.snapshot["runs"][label] = {
                "run": {"id": ident, "path": workflow, "head_sha": HEAD, "repository": {"full_name": REPO},
                        "run_attempt": 1, "status": "completed", "conclusion": "success"},
                "jobs": [{"name": name, "status": "completed", "conclusion": "success"} for name in gate.JOBS[label]],
                "artifacts": [],
            }
        self.files = {}
        self.write("build", self.build_files())
        self.write("goda", self.static_files("goda"))
        self.write("copy20", self.static_files("copy20"))
        self.write("api35", self.acceptance_files("ci", 35))
        self.write("api36", self.acceptance_files("api36", 36))

    def build_files(self):
        filename = "TsubakiReaderNext-v0.6.1-debug.apk"
        return {"BUILD-MANIFEST.txt": f"APPLICATION_ID={gate.APP_ID}\nVERSION_NAME=0.6.1\nVERSION_CODE=14\n"
                                      f"GIT_SHA={CHECKOUT}\nCI_RUN_ID=101\n",
                "SHA256SUMS.txt": gate.sha256(APK) + "  " + filename + "\n", filename: APK}

    def static_files(self, kind):
        goda = kind == "goda"
        pin = gate.GODA_PIN if goda else gate.COPY20_PIN
        name = "GODA_APK_STATIC_PREFLIGHT.json" if goda else "COPY20_COPYMANGA_STATIC_PREFLIGHT.json"
        report = {"status": "PASS_STATIC_PREFLIGHT_ONLY", "executed": False, "third_party_code_executed": False,
                  "catalog_package": "eu.kanade.tachiyomi.extension.zh." + ("baozimhorg" if goda else "copymanga"),
                  "repository_signing_fingerprint_sha256": pin, "apk_signer_fingerprints_sha256": [pin],
                  "signature_verified_by_apksigner": True, "package_and_version_match_catalog": True,
                  "release_asset_digest_match": True, "apk_sha256": gate.sha256(EXT), "apk_size_bytes": len(EXT)}
        if goda:
            report.update(catalog_signer_matches_pinned_fingerprint=True, release_asset_sha256=gate.sha256(EXT),
                          release_asset_size_bytes=len(EXT))
        return {name: json.dumps(report), "extension.apk": EXT}

    def acceptance_files(self, kind, api):
        run = self.snapshot["runs"][kind]["run"]
        keys = {key: "0" for key in gate.EXIT_KEYS}
        keys.update(MANGA_OS_FORCE_STOP_TERMINATION="PASS old_pid=1 new_process_required=YES",
                    MANGA_OS_FORCE_STOP_RESTORE="PASS page=2/3 mode=LTR offline=YES",
                    SHENSHI_RUNTIME_ACCEPTANCE="BLOCKED_EXTERNAL")
        perf = {"schema_version": 1, "status": "PASS_READER_SUITE_AND_BENCHMARKS",
                "suite_passed": True, "benchmarks_passed": True, "distinct_test_count": 20, "passed_test_count": 20,
                "provenance": {"github_sha": CHECKOUT, "github_run_id": str(run["id"]), "github_run_attempt": "1"},
                "benchmarks": {marker: {"passed": True, "metrics": {"api": api}} for marker in gate.BENCHMARKS}}
        return {"acceptance/RESULT.txt": "\n".join(f"{k}={v}" for k, v in sorted(keys.items())),
                "acceptance/MangaProcessDeathPair/runner.log": "MANGA_PROCESS_DEATH_PAIR_TESTS=9/9_PASS\n",
                "acceptance/MangaReaderUiTest/reader-performance.json": json.dumps(perf)}

    def write(self, key, files):
        kind, name, _ = gate.ARTIFACTS[key]
        context = self.snapshot["runs"][kind]
        ident = 200 + list(gate.ARTIFACTS).index(key)
        path = self.dir / f"{ident}.zip"
        with zipfile.ZipFile(path, "w") as z:
            for member, data in files.items():
                z.writestr(member, data)
        self.files[key] = files
        context["artifacts"] = [a for a in context["artifacts"] if a["name"] != name]
        context["artifacts"].append({"id": ident, "name": name, "expired": False,
                                     "digest": "sha256:" + gate.digest_file(path),
                                     "workflow_run": {"id": context["run"]["id"], "head_sha": HEAD}})
        return path

    def audit(self):
        return gate.status_snapshot(self.snapshot, self.dir)

    def test_complete_exact_candidate_ready(self):
        result = self.audit()
        self.assertEqual("READY_DEBUG_CANDIDATE", result["status"], result)
        self.assertEqual(CHECKOUT, result["checks"]["build"]["git_sha"])
        self.assertEqual("BLOCKED_EXTERNAL", result["checks"]["api36"]["shenshi_runtime"])
        self.assertEqual(5, len(result["checks"]))

    def test_still_running_is_waiting_even_with_available_reports(self):
        node = self.snapshot["runs"]["api36"]
        node["run"].update(status="in_progress", conclusion=None)
        node["jobs"][0].update(status="in_progress", conclusion=None)
        node["artifacts"] = []
        result = self.audit()
        self.assertEqual("WAITING", result["status"], result)
        self.assertIn("api36", " ".join(result["pending"]))

    def test_failed_workflow_blocks(self):
        self.snapshot["runs"]["ci"]["run"]["conclusion"] = "failure"
        self.assertEqual("BLOCKED", self.audit()["status"])

    def test_head_and_run_binding_mismatch_blocks(self):
        self.snapshot["runs"]["api36"]["artifacts"][0]["workflow_run"]["head_sha"] = "3" * 40
        result = self.audit()
        self.assertEqual("BLOCKED", result["status"])
        self.assertIn("different run/head", " ".join(result["errors"]))

    def test_archive_tampering_blocks_before_content_validation(self):
        path = self.dir / "200.zip"
        path.write_bytes(path.read_bytes() + b"tamper")
        self.assertIn("archive digest mismatch", " ".join(self.audit()["errors"]))

    def test_apk_checksum_mismatch_blocks_even_with_valid_archive_digest(self):
        files = copy.deepcopy(self.files["build"])
        files["TsubakiReaderNext-v0.6.1-debug.apk"] += b"changed"
        self.write("build", files)
        self.assertIn("APK SHA-256 mismatch", " ".join(self.audit()["errors"]))

    def test_matrix_failure_and_missing_case_block(self):
        files = copy.deepcopy(self.files["api35"])
        files["acceptance/RESULT.txt"] = files["acceptance/RESULT.txt"].replace("MangaReaderUiTest_EXIT=0", "MangaReaderUiTest_EXIT=1")
        self.write("api35", files)
        self.assertIn("non-passing matrix", " ".join(self.audit()["errors"]))
        files["acceptance/RESULT.txt"] = files["acceptance/RESULT.txt"].replace("MangaReaderUiTest_EXIT=1", "")
        self.write("api35", files)
        self.assertIn("incomplete acceptance matrix", " ".join(self.audit()["errors"]))

    def test_different_checkout_or_api_never_ready(self):
        files = copy.deepcopy(self.files["api36"])
        name = "acceptance/MangaReaderUiTest/reader-performance.json"
        perf = json.loads(files[name])
        perf["provenance"]["github_sha"] = "3" * 40
        files[name] = json.dumps(perf)
        self.write("api36", files)
        self.assertIn("different checkout commits", " ".join(self.audit()["errors"]))
        perf["benchmarks"]["MANGA_READER_FLICK_PERF"]["metrics"]["api"] = 35
        files[name] = json.dumps(perf)
        self.write("api36", files)
        self.assertIn("wrong device API", " ".join(self.audit()["errors"]))

    def test_missing_static_flag_or_rerun_rejected(self):
        files = copy.deepcopy(self.files["goda"])
        name = "GODA_APK_STATIC_PREFLIGHT.json"
        report = json.loads(files[name])
        report["release_asset_digest_match"] = False
        files[name] = json.dumps(report)
        self.write("goda", files)
        self.assertIn("missing required static verification flag", " ".join(self.audit()["errors"]))
        self.snapshot["runs"]["ci"]["run"]["run_attempt"] = 2
        self.assertIn("fresh first-attempt", " ".join(self.audit()["errors"]))


if __name__ == "__main__":
    unittest.main()
