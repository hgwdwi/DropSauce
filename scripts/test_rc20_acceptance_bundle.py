#!/usr/bin/env python3
"""Host-only acceptance bundle regression tests. Mock APK inspection; no actual Android APK."""
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch
import prepare_rc20_device_acceptance as qa
from verify_rc20_upgrade import digest, PREVIEW

class BundleTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.dir = Path(self.tmp.name)
        self.commit = qa.CANDIDATE
        self.name = f"DropSauce-RC20-preview-{self.commit[:12]}.apk"
        (self.dir / self.name).write_bytes(b"synthetic not an APK")
        (self.dir / "COMMIT.txt").write_text(self.commit+"\n")
        (self.dir / "RUNTIME_DEPENDENCIES.txt").write_text("synthetic")
        self.actual = {"package":PREVIEW,"version_code":84,"version_name":"1.2.0",
                       "sha256":digest(self.dir/self.name),"signers":["a"*64]}
        self.metadata = {"commit":self.commit,"channel":"preview",
            "apk":dict(self.actual,filename=self.name,bytes=(self.dir/self.name).stat().st_size)}
        self.write_metadata()
        self.mock = patch.object(qa,"inspect",return_value=self.actual)
        self.inspect = self.mock.start()
        self.addCleanup(self.mock.stop)

    def write_metadata(self):
        (self.dir/"BUILD_METADATA.json").write_text(json.dumps(self.metadata))
        self.checksums()

    def checksums(self):
        names = [self.name,"COMMIT.txt","RUNTIME_DEPENDENCIES.txt","BUILD_METADATA.json"]
        (self.dir/"SHA256SUMS.txt").write_text("".join(f"{digest(self.dir/n)}  {n}\n" for n in names))

    def verify(self):
        return qa.verify_bundle(self.dir,self.commit,"mock-aapt","mock-apksigner")

    def test_valid_fixture_is_not_install_or_release_evidence(self):
        report = self.verify()
        self.assertTrue(report["artifact_checksums_verified"])
        self.assertFalse(report["publication_authorized"])
        self.assertFalse(report["device_installation_executed"])
        self.assertFalse(report["trusted_production_signer_verified"])

    def test_changed_apk_is_rejected_before_inspection(self):
        (self.dir/self.name).write_bytes(b"changed")
        with self.assertRaises(ValueError):
            self.verify()
        self.inspect.assert_not_called()

    def test_wrong_commit_with_matching_checksums_is_rejected(self):
        (self.dir/"COMMIT.txt").write_text("b"*40)
        self.checksums()
        with self.assertRaises(ValueError):
            self.verify()
        self.inspect.assert_not_called()

    def test_duplicate_or_traversal_checksum_entries_are_rejected(self):
        manifest = self.dir/"SHA256SUMS.txt"
        original = manifest.read_text()
        for extra in (original.splitlines()[0]+"\n", "a"*64+"  ../escape\n"):
            manifest.write_text(original+extra)
            with self.assertRaises(ValueError):
                self.verify()

    def test_missing_manifest_entry_is_rejected(self):
        manifest = self.dir/"SHA256SUMS.txt"
        manifest.write_text("\n".join(manifest.read_text().splitlines()[:-1])+"\n")
        with self.assertRaises(ValueError):
            self.verify()

    def test_actual_package_mismatch_is_rejected(self):
        self.inspect.return_value = dict(self.actual,package="wrong.package")
        with self.assertRaises(ValueError):
            self.verify()

    def test_actual_certificate_mismatch_is_rejected(self):
        self.inspect.return_value = dict(self.actual,signers=["b"*64])
        with self.assertRaises(ValueError):
            self.verify()

if __name__=="__main__":
    unittest.main(verbosity=2)
