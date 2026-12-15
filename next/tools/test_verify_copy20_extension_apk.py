#!/usr/bin/env python3
"""Unit tests for the Copy20 APK manifest metadata reader."""
from __future__ import annotations

import importlib.util
from pathlib import Path
import unittest


SCRIPT = Path(__file__).with_name("verify-copy20-extension-apk.py")
SPEC = importlib.util.spec_from_file_location("verify_copy20_extension_apk", SCRIPT)
assert SPEC is not None and SPEC.loader is not None
MODULE = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(MODULE)


class Copy20ExtensionApiMetadataTest(unittest.TestCase):
    def test_reads_android_typed_float(self) -> None:
        manifest = """
E: meta-data
  A: android:name(0x01010003)="tachiyomix.extensionLib" (Raw: "tachiyomix.extensionLib")
  A: android:value(0x01010024)=(type 0x04)0x3fcccccd
"""
        value = MODULE.parse_extension_api(manifest)
        self.assertTrue(MODULE.extension_api_matches(value))

    def test_reads_string_value(self) -> None:
        manifest = """
E: meta-data
  A: android:name(0x01010003)="tachiyomix.extensionLib"
  A: android:value(0x01010024)="1.6" (Raw: "1.6")
"""
        value = MODULE.parse_extension_api(manifest)
        self.assertEqual(value, "1.6")
        self.assertTrue(MODULE.extension_api_matches(value))

    def test_attribute_order_does_not_matter(self) -> None:
        manifest = """
E: meta-data
  A: android:value(0x01010024)=(type 0x04)0x3fcccccd
  A: android:name(0x01010003)="tachiyomix.extensionLib"
"""
        value = MODULE.parse_extension_api(manifest)
        self.assertTrue(MODULE.extension_api_matches(value))

    def test_ignores_other_metadata_elements(self) -> None:
        manifest = """
E: meta-data
  A: android:name(0x01010003)="unrelated.metadata"
  A: android:value(0x01010024)=(type 0x04)0x3fcccccd
E: meta-data
  A: android:name(0x01010003)="tachiyomix.extensionLib"
  A: android:value(0x01010024)=(type 0x04)0x3fc00000
"""
        value = MODULE.parse_extension_api(manifest)
        self.assertFalse(MODULE.extension_api_matches(value))

    def test_missing_metadata_fails_closed(self) -> None:
        self.assertIsNone(MODULE.parse_extension_api("E: application\n"))
        self.assertFalse(MODULE.extension_api_matches(None))


if __name__ == "__main__":
    unittest.main(verbosity=2)
