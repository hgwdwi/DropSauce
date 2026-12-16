#!/usr/bin/env python3
"""Offline, non-executing tests for the modern Keiyoushi static preflight."""
from __future__ import annotations

import copy
import hashlib
import importlib.util
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

SCRIPT = Path(__file__).with_name("verify-keiyoushi-extension-apk.py")
spec = importlib.util.spec_from_file_location("verify_keiyoushi", SCRIPT)
verify = importlib.util.module_from_spec(spec)
assert spec.loader is not None
spec.loader.exec_module(verify)

PAYLOAD = b"fixture apk bytes; never executed"
SHA = hashlib.sha256(PAYLOAD).hexdigest()
TAG = "fixture-3"
VERSION = "1.6.40"
FILENAME = f"tachiyomi-zh.baozimhorg-v{VERSION}.apk"
APK_URL = f"https://github.com/keiyoushi/extensions/releases/download/{TAG}/{FILENAME}"


def index_fixture():
    return {
        "name": "Keiyoushi",
        "signingKey": verify.PINNED_SIGNER,
        "extensionList": {"extensions": [{
            "packageName": verify.PACKAGE,
            "name": "GoDa",
            "extensionLib": "1.6",
            "versionName": VERSION,
            "versionCode": "106040",
            "resources": {"apkUrl": APK_URL},
            "sources": [{"name": verify.EXPECTED_SOURCE}],
        }]},
    }


def release_fixture():
    return {
        "tag_name": TAG,
        "assets": [{
            "name": FILENAME,
            "browser_download_url": APK_URL,
            "digest": "sha256:" + SHA,
            "size": len(PAYLOAD),
        }],
    }


class StaticPreflightTests(unittest.TestCase):
    def test_pin_matches_android_application(self):
        source = Path(__file__).resolve().parents[1] / "app/src/main/kotlin/io/github/hgwdwi/tsubakireader/next/source/MangaCatalogManagement.kt"
        self.assertIn(f'const val DEFAULT_SIGNER = "{verify.PINNED_SIGNER}"', source.read_text(encoding="utf-8"))

    def test_modern_index_requires_no_legacy_repo_json(self):
        self.assertEqual(verify.PINNED_SIGNER, verify.verify_catalog_signer(index_fixture()))
        self.assertEqual(
            verify.PINNED_SIGNER,
            verify.verify_catalog_signer(index_fixture(), {"meta": {"signingKeyFingerprint": verify.PINNED_SIGNER}}),
        )

    def test_rejects_missing_changed_or_mismatched_signer(self):
        for key in ("", "invalid", "a" * 64):
            index = index_fixture()
            index["signingKey"] = key
            with self.subTest(key=key), self.assertRaises(SystemExit):
                verify.verify_catalog_signer(index)
        with self.assertRaises(SystemExit):
            verify.verify_catalog_signer(index_fixture(), {"meta": {"signingKeyFingerprint": "b" * 64}})

    def test_catalog_identity_and_version(self):
        self.assertEqual((TAG, FILENAME, APK_URL), verify.release_coordinates(verify.find_catalog_entry(index_fixture())))
        index = index_fixture()
        index["extensionList"]["extensions"].append(copy.deepcopy(index["extensionList"]["extensions"][0]))
        with self.assertRaises(SystemExit):
            verify.find_catalog_entry(index)
        for field, value in (("extensionLib", "2.0"), ("versionName", "oops"), ("versionCode", "0"), ("sources", [])):
            index = index_fixture()
            index["extensionList"]["extensions"][0][field] = value
            with self.subTest(field=field), self.assertRaises(SystemExit):
                verify.find_catalog_entry(index)

    def test_only_official_exact_release_asset_url(self):
        for url in (
            APK_URL.replace("https:", "http:"),
            APK_URL.replace("github.com", "github.com.evil.example"),
            APK_URL.replace("keiyoushi/extensions", "someone/extensions"),
            APK_URL.replace(FILENAME, "wrong.apk"),
            APK_URL + "?download=1",
            APK_URL.replace(TAG, ".."),
        ):
            entry = verify.find_catalog_entry(index_fixture())
            entry["resources"]["apkUrl"] = url
            with self.subTest(url=url), self.assertRaises(SystemExit):
                verify.release_coordinates(entry)

    def test_release_asset_digest_size_and_identity(self):
        self.assertEqual((SHA, len(PAYLOAD)), verify.verify_release_asset(release_fixture(), TAG, FILENAME, APK_URL))
        for field, value in (
            ("name", "not.apk"), ("digest", None), ("digest", "md5:bad"),
            ("size", 0), ("size", verify.MAX_APK_BYTES + 1),
            ("browser_download_url", APK_URL + "?other=1"),
        ):
            release = release_fixture()
            release["assets"][0][field] = value
            with self.subTest(field=field, value=value), self.assertRaises(SystemExit):
                verify.verify_release_asset(release, TAG, FILENAME, APK_URL)
        release = release_fixture()
        release["assets"].append(copy.deepcopy(release["assets"][0]))
        with self.assertRaises(SystemExit):
            verify.verify_release_asset(release, TAG, FILENAME, APK_URL)
        release = release_fixture()
        release["tag_name"] = "different-tag"
        with self.assertRaises(SystemExit):
            verify.verify_release_asset(release, TAG, FILENAME, APK_URL)

    def test_bytes_must_match_digest_and_size(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "fixture.apk"
            path.write_bytes(PAYLOAD)
            self.assertEqual((SHA, len(PAYLOAD)), verify.verify_apk_bytes(path, SHA, len(PAYLOAD)))
            with self.assertRaises(SystemExit):
                verify.verify_apk_bytes(path, SHA, len(PAYLOAD) + 1)
            path.write_bytes(b"X" + PAYLOAD[1:])
            with self.assertRaises(SystemExit):
                verify.verify_apk_bytes(path, SHA, len(PAYLOAD))

    def test_signer_must_be_exactly_pinned(self):
        good = "Signer #1 certificate SHA-256 digest: " + verify.PINNED_SIGNER
        self.assertEqual({verify.PINNED_SIGNER}, verify.verify_signature_output(good, verify.PINNED_SIGNER))
        for output in ("", "Signer #1 certificate SHA-256 digest: " + "c" * 64,
                       good + "\nSigner #2 certificate SHA-256 digest: " + "c" * 64):
            with self.subTest(output=output), self.assertRaises(SystemExit):
                verify.verify_signature_output(output, verify.PINNED_SIGNER)

    def test_end_to_end_mock_tools_without_repo_json_or_execution(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            index_path = root / "index.json"
            index_path.write_text(json.dumps(index_fixture()), encoding="utf-8")
            output_dir = root / "out"
            calls = []

            def fake_run(command):
                calls.append(command)
                if command[0] == "curl":
                    destination = Path(command[-1])
                    if destination.name == "release.json":
                        self.assertIn("https://api.github.com/repos/keiyoushi/extensions/releases/tags/" + TAG, command)
                        destination.write_text(json.dumps(release_fixture()), encoding="utf-8")
                    else:
                        self.assertIn(APK_URL, command)
                        destination.write_bytes(PAYLOAD)
                    return ""
                if command[0] == "fake-apksigner":
                    return "Signer #1 certificate SHA-256 digest: " + verify.PINNED_SIGNER
                if command[0] == "fake-aapt":
                    return f"package: name='{verify.PACKAGE}' versionCode='106040' versionName='{VERSION}'\n"
                self.fail("Unexpected execution: " + repr(command))

            args = ["verify", "--index-json", str(index_path), "--output-dir", str(output_dir),
                    "--apksigner", "fake-apksigner", "--aapt", "fake-aapt"]
            with patch.object(sys, "argv", args), patch.object(verify, "run", fake_run), patch("builtins.print"):
                self.assertEqual(0, verify.main())
            report = json.loads((output_dir / "GODA_APK_STATIC_PREFLIGHT.json").read_text(encoding="utf-8"))
            self.assertTrue(report["catalog_signer_matches_pinned_fingerprint"])
            self.assertTrue(report["release_asset_digest_match"])
            self.assertTrue(report["signature_verified_by_apksigner"])
            self.assertFalse(report["third_party_code_executed"])
            self.assertEqual(["curl", "curl", "fake-apksigner", "fake-aapt"], [call[0] for call in calls])


if __name__ == "__main__":
    unittest.main()
