import json
from pathlib import Path
import tempfile
import subprocess
import unittest
from unittest.mock import patch
import zipfile

from build_private_preview import prepare, check_apk, build, ASSET, ZIP_ASSET

class PrivatePackTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)

    def write(self, name, obj):
        path = self.root / name
        path.write_text(json.dumps(obj), encoding="utf-8-sig")
        return path

    def source(self, name, url="https://example.invalid"):
        return {"bookSourceName": name, "bookSourceUrl": url, "enabled": False,
                "unknownRule": {"keep": "unchanged"}}

    def test_merge_last_wins_and_preserves_rules(self):
        first = self.write("a.json", [self.source("old"), self.source("other", "https://other.invalid")])
        second = self.write("b.json", self.source("new"))
        data, report = prepare([first, second])
        self.assertEqual([self.source("new"), self.source("other", "https://other.invalid")], json.loads(data))
        self.assertEqual({"input_records": 3, "unique_urls": 2, "duplicates": 1}, report)

    def test_reject_missing_identity(self):
        with self.assertRaises(ValueError):
            prepare([self.write("bad.json", [{"bookSourceName": "missing URL"}])])

    def test_reject_duplicate_json_key(self):
        path = self.root / "duplicate.json"
        path.write_text('{"bookSourceName":"a","bookSourceName":"b","bookSourceUrl":"https://example.invalid"}')
        with self.assertRaises(ValueError):
            prepare([path])

    def test_reject_oversize(self):
        path = self.root / "large.json"
        path.write_bytes(b" " * (4 * 1024 * 1024 + 1))
        with self.assertRaises(ValueError):
            prepare([path])

    def test_verify_embedded_asset(self):
        data, _ = prepare([self.write("source.json", self.source("sample"))])
        apk = self.root / "sample.apk"
        with zipfile.ZipFile(apk, "w") as z:
            z.writestr(ZIP_ASSET, data)
        check_apk(apk, data)
        with self.assertRaises(ValueError):
            check_apk(apk, b"[]")

    def test_missing_asset(self):
        apk = self.root / "public.apk"
        with zipfile.ZipFile(apk, "w") as z:
            z.writestr("AndroidManifest.xml", b"fixture")
        with self.assertRaises(ValueError):
            check_apk(apk, b"[]")

    def run_private_build(self, fail_build=False, fail_cleanup=False):
        repo = self.root / "repo"
        repo.mkdir()
        output = self.root / "private"
        source = self.write("sources.json", self.source("synthetic"))
        commit = "a" * 40
        asset = repo / ASSET
        apk = repo / "app/build/outputs/apk/github/preview/test.apk"
        calls = []

        def fake_git(root, *args):
            if args[0] == "rev-parse":
                return commit
            if args[0] == "check-ignore":
                return ASSET
            return ""

        def fake_gradle(command, **kwargs):
            calls.append(command)
            if ":app:assembleGithubPreview" in command:
                self.assertTrue(asset.is_file())
                if fail_build:
                    raise subprocess.CalledProcessError(1, command)
                apk.parent.mkdir(parents=True)
                with zipfile.ZipFile(apk, "w") as z:
                    z.writestr(ZIP_ASSET, asset.read_bytes())
            else:
                self.assertFalse(asset.exists())
                self.assertEqual([], list(output.iterdir()))
                if fail_cleanup:
                    raise subprocess.CalledProcessError(1, command)
                apk.unlink(missing_ok=True)

        with patch("build_private_preview.git", side_effect=fake_git), \
                patch("build_private_preview.subprocess.run", side_effect=fake_gradle):
            if fail_build or fail_cleanup:
                with self.assertRaises(subprocess.CalledProcessError):
                    build(repo, [source], output, commit)
            else:
                build(repo, [source], output, commit)
        self.assertFalse(asset.exists())
        self.assertEqual(2, len(calls))
        return output

    def test_publish_only_after_cleanup(self):
        output = self.run_private_build()
        report = json.loads((output / "PRIVATE-build-report.json").read_text())
        self.assertTrue(report["post_build_cleanup_verified"])
        self.assertTrue(report["packaged_asset_verified"])
        self.assertFalse(report["live_reading_verified"])
        self.assertEqual(1, len(list(output.glob("*.apk"))))

    def test_cleanup_failure_blocks_publication(self):
        output = self.run_private_build(fail_cleanup=True)
        self.assertEqual([], list(output.iterdir()))

    def test_build_failure_attempts_cleanup(self):
        output = self.run_private_build(fail_build=True)
        self.assertEqual([], list(output.iterdir()))
