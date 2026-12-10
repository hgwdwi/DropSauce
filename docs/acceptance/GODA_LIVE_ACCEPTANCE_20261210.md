# GoDa 1.6.40 Live Acceptance Report

**Date:** 2026-12-10  
**Workflow:** [Run #15](https://github.com/hgwdwi/DropSauce/actions/runs/48498109455)  
**Result:** PASS  
**Execution environment:** Disposable Android SDK emulator, Android 15 / API 35, x86_64, `emulator-5554`

## Approved artifact

| Field | Verified value |
|---|---|
| Package | `eu.kanade.tachiyomi.extension.zh.baozimhorg` |
| Source | `GoDa漫画` |
| Version | `1.6.40` |
| Version code | `106040` |
| APK SHA-256 | `3bb0c956910fbc33dd6f471c2eb86aaf1503b56df99bc1bbdb679429e62cf112` |
| APK size | `70,379` bytes |
| Repository signer SHA-256 | `9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2` |
| Signature verified | YES |
| Catalog manifest matched | YES |

## Live test results

The instrumentation test `MihonLiveExtensionTest.trustedExtensionSearchChapterAndThreePages` passed: **1 test, 0 failures, 0 errors, 0 skipped**.

| Check | Result | Evidence |
|---|---|---|
| Load the exact approved extension | PASS | `LIVE_EXTENSION_LOADED` |
| Search exact title `脑洞学生会` | PASS | `LIVE_MIHON_SEARCH_PASS` |
| Resolve exact chapter `第179话` | PASS | 11 pages returned |
| Download and decode first three pages | PASS | Three unique SHA-256 digests; dimensions each at least 200×200 |
| Reload source state | PASS | `LIVE_MIHON_SOURCE_PERSISTENCE_PASS` |
| Preserve disabled state | PASS | `disabled=PASS` |
| Uninstall private extension | PASS | Package no longer listed |
| Delete private extension APK | PASS | `private_apk_deleted=PASS` |
| Delete prepared temporary APK | PASS | `prepared_apk_deleted=PASS` |

### First three page payloads

| Page index | Bytes | SHA-256 |
|---:|---:|---|
| 0 | 292,398 | `9847b6850181ad0decdeabadd18ab8c3c5a18428497196eea449179050b69c60` |
| 1 | 319,884 | `7fa0704b70436a5dc7816e59b9ca4e111f5b7662f12cd129dd3adddc341b4e61` |
| 2 | 342,070 | `866a16477764a8d10392a4c74ad2fb2d3eeb9f206967c568b9f7169c934c82e8` |

## Safety and scope

- The approved SHA-256 was compared with the freshly downloaded official catalog artifact before extension execution.
- The extension ran only inside the disposable Android 15 emulator.
- The instrumentation test independently checked emulator identity and debug-app status before installing the GoDa package.
- Cleanup assertions passed; the private extension APK and prepared APK were deleted.
- No physical device was used.

## Evidence artifact

GitHub Actions artifact: `goda-mihon-isolated-acceptance`  
Artifact ID: `16380590080`  
Artifact SHA-256: `dedf904f953fc4267b5158e3e43703b3eb51c26d93d8d543819526ccdf59b539`  
Retention expiry: 2026-12-24.

## Acceptance boundary

This result proves the GoDa extension can be loaded through the Mihon runtime, search the specified title, resolve chapter 179, fetch and decode three pages, restore source state, and clean up on a disposable Android 15 emulator.

It does **not** by itself claim a full manual UI acceptance of every reader screen or guarantee that the source will remain online indefinitely. The next validation stage is end-to-end UI integration and a regression check through the app's actual navigation and reader screens.
