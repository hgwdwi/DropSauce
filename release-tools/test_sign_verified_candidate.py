import base64
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile
import sign_verified_candidate as sign
import verify_reader_candidate as gate

HEAD = "1" * 40
APK = b"PK\x03\x04test-apk"
PIN = "a" * 64
REPO = "hgwdwi/DropSauce"
NAME = "TsubakiReaderNext-v0.6.1-debug.apk"
BADGING = "package: name='io.github.hgwdwi.tsubakireader.next' versionCode='14' versionName='0.6.1'\napplication-debuggable\n"

class SigningTests(unittest.TestCase):
    def setUp(self):
        self.t = tempfile.TemporaryDirectory()
        self.addCleanup(self.t.cleanup)
        self.root = Path(self.t.name)
        self.output = self.root / "out"
        self.env = dict(zip(sign.SECRET_NAMES, [base64.b64encode(b"fixture").decode(), "store-pass", "key-pass"]))
        self.env.update({sign.PIN: PIN, sign.ALIAS: "test"})
        archive = self.root / "42.zip"
        with zipfile.ZipFile(archive, "w") as z:
            z.writestr("BUILD-MANIFEST.txt", f"APPLICATION_ID={gate.APP_ID}\nVERSION_NAME=0.6.1\nVERSION_CODE=14\nGIT_SHA={HEAD}\nCI_RUN_ID=123\n")
            z.writestr("SHA256SUMS.txt", gate.sha256(APK) + "  " + NAME)
            z.writestr(NAME, APK)
        with zipfile.ZipFile(archive) as z:
            self.build = gate.read_build(z, {"id": 123}) | {"artifact_id": 42, "archive_sha256": gate.digest_file(archive)}
        self.report = {"status": "READY_DEBUG_CANDIDATE", "errors": [], "pending": [],
                       "repository": REPO, "expected_head_sha": HEAD,
                       "checks": {k: {} for k in gate.ARTIFACTS} | {"build": self.build}}
        self.signer_pin = PIN
        self.signed = False

    def tool(self, args, env):
        if args[0] == "aapt":
            return BADGING
        if args[1] == "sign":
            self.assertNotIn(sign.SECRET_NAMES[0], env)
            self.assertEqual(env[sign.SECRET_NAMES[1]], "store-pass")
            key = Path(args[args.index("--ks") + 1])
            self.assertEqual(key.stat().st_mode & 0o777, 0o600)
            self.assertNotIn("store-pass", args)
            Path(args[args.index("--out") + 1]).write_bytes(b"signed-apk")
            self.signed = True
        else:
            self.assertTrue(all(x not in env for x in sign.SECRET_NAMES))
        if args[1] == "verify":
            return f"Signer #1 certificate SHA-256 digest: {self.signer_pin}\n"
        return ""

    def run_sign(self):
        with patch.object(sign, "command", side_effect=self.tool):
            return sign.signing(APK, self.build, self.env, self.output, "apksigner", "aapt", "zipalign")

    def test_valid_candidate(self):
        b, a = sign.load_candidate(self.report, self.root, REPO, HEAD)
        self.assertEqual(a, APK)
        self.assertEqual(b, self.build)

    def test_waiting_blocked(self):
        self.report["status"] = "WAITING"
        with self.assertRaisesRegex(ValueError, "not accepted"):
            sign.load_candidate(self.report, self.root, REPO, HEAD)

    def test_tampered_archive(self):
        p = self.root / "42.zip"
        p.write_bytes(p.read_bytes() + b"tamper")
        with self.assertRaisesRegex(ValueError, "digest changed"):
            sign.load_candidate(self.report, self.root, REPO, HEAD)

    def test_wrong_head(self):
        with self.assertRaisesRegex(ValueError, "identity mismatch"):
            sign.load_candidate(self.report, self.root, REPO, "2" * 40)

    def test_missing_key_fails_closed(self):
        del self.env[sign.SECRET_NAMES[0]]
        with self.assertRaisesRegex(ValueError, "missing"):
            self.run_sign()
        self.assertFalse(self.output.exists())

    def test_oversized_encoded_keystore_blocks(self):
        self.env[sign.SECRET_NAMES[0]] = base64.b64encode(b"x" * (36 * 1024 + 1)).decode()
        with self.assertRaisesRegex(ValueError, "size limit"):
            self.run_sign()
        self.assertFalse(self.output.exists())

    def test_pin_mismatch_and_no_output(self):
        self.signer_pin = "b" * 64
        with self.assertRaisesRegex(ValueError, "does not match"):
            self.run_sign()
        self.assertFalse(self.output.exists())
        self.assertFalse(list(self.root.glob("tsubaki-sign-*")))

    def test_success_only_public_files(self):
        result = self.run_sign()
        self.assertEqual(result["status"], "SIGNED_TEST_ARTIFACT_ONLY")
        self.assertFalse(result["upgrade_tested"])
        self.assertEqual(set(p.name for p in self.output.iterdir()), {sign.OUTPUT_NAME, "SIGNING-MANIFEST.json", "SHA256SUMS.txt"})
        self.assertFalse(list(self.root.glob("tsubaki-sign-*")))
        self.assertEqual(result["signed_apk_sha256"], hashlib.sha256(b"signed-apk").hexdigest())

    def test_refuse_overwrite(self):
        self.output.mkdir()
        with self.assertRaisesRegex(ValueError, "already exists"):
            self.run_sign()

if __name__ == "__main__":
    unittest.main()
