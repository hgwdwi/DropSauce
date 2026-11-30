# RC3-A Chinese localization

RC2 user report: novel and comic both open on device; English UI observed. This is partial manual acceptance, not full device acceptance.
APK resource table contains zh-CN, zh-TW and zh-HK configurations. APK SHA-256: f16978da39c71ffec1f89b0da341a177004137c3648b370594c1db1f19057b48.
Source inventory (five primary default resource files, translatable string/plural entries): 1424 total, 749 matched before; 91 translations added, 840 matched after, 584 unmatched. Hardcoded text and other resource types not counted.
Default zh-CN only on first initialization without a stored app locale; retain nonempty Android 13+ platform language and any stored language, including empty follow-system. An existing install with no stored preference and empty platform selection is treated as unset and initialized once. Android 13+ language picker reads current platform app locales and applies explicit changes. Five policy tests added; Android lifecycle and switching require device verification.
No production reader changes, no release/merge. Build and lint pending.
