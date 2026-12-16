import unittest
from verify_apk_upgrade import assess, parse_badging, parse_signers

A = "a" * 64
B = "b" * 64
PKG = "io.github.hgwdwi.tsubakireader.next"

class UpgradeTests(unittest.TestCase):
    def apk(self, cert=A, code=14, package=PKG):
        return {"package": package, "version_code": code, "version_name": "0.6.1", "signers": [cert]}

    def test_same_signer_and_version(self):
        self.assertEqual(assess(self.apk(), self.apk(), PKG)["status"], "STATIC_UPGRADE_COMPATIBLE")

    def test_signature_change(self):
        result = assess(self.apk(), self.apk(B), PKG)
        self.assertEqual(result["status"], "BLOCKED_UPGRADE")
        self.assertEqual(result["reasons"], ["SIGNER_MISMATCH"])

    def test_package_and_downgrade(self):
        result = assess(self.apk(code=15), self.apk(package="other.app"), PKG)
        self.assertEqual(result["reasons"], ["PACKAGE_MISMATCH", "VERSION_DOWNGRADE"])

    def test_signer_parse_sorted(self):
        self.assertEqual(parse_signers(f"Signer #1 certificate SHA-256 digest: {B}\nSigner #2 certificate SHA-256 digest: {A}\n"), [A,B])

    def test_invalid_signer_output(self):
        for output in ("", "Signer #1 certificate SHA-256 digest: zz",
                       f"Signer #2 certificate SHA-256 digest: {A}",
                       f"Signer #1 certificate SHA-256 digest: {A}\nSigner #1 certificate SHA-256 digest: {B}"):
            with self.subTest(output=output):
                with self.assertRaises(ValueError):
                    parse_signers(output)

    def test_badging(self):
        out = f"package: name='{PKG}' versionCode='14' versionName='0.6.1' platformBuildVersionName='17'\nsdkVersion:'26'\n"
        self.assertEqual(parse_badging(out), {"package": PKG, "version_code": 14, "version_name": "0.6.1"})

    def test_invalid_badging(self):
        for out in ("", "package: name='x' versionCode='abc' versionName='x'",
                    "package: name='x' versionCode='1' versionName='x' versionCodeMajor='1'"):
            with self.assertRaises(ValueError):
                parse_badging(out)

if __name__ == "__main__":
    unittest.main()
