import json
from pathlib import Path
import tempfile
import unittest
import zipfile

from build_private_preview import prepare, check_apk, ZIP_ASSET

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
