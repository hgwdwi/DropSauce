# RC16-F — candidate verification and preview packaging

RC15 base at RC16 inception: 215a32c094732f228f8c03c6f47e707d1b3ddd7e. Current upstream RC15: bf76e322b3ea204e18d493f241452f04fdba451c. Before F changes RC16 was 45 commits ahead and one behind; that sole upstream locale repair is already present with identical blob 9fee2d53df95025514971cff0c69e371e3b5513b. This is content reconciliation, not branch-history merging. RC15 replacement run 46560789706 was still in progress at inspection; retain its independent acceptance gate.

## CI
The exact-head workflow inherits RC15 gates and adds scripts/audit_rc16_library.py. It checks 35 or more RC16 UI resource references across English/Simplified Chinese/Japanese and matching placeholders, plus the named 13 new JVM and 2 Android regression declarations. Static inspection confirms the declarations and resource references exist, not that the tests pass. The workflow runs full GithubDebug unit tests, strict GithubPreview lint, Android test APK compilation, and shrink-enabled universal preview build. It uploads the exact-commit preview APK, COMMIT.txt and SHA256SUMS.txt for 14 days, only after prior steps pass. Draft PR is verification only, not a release or merge authorization.

## Device acceptance (pending)
- Upgrade from RC15 with pre-existing local and online library, groups, bookmarks, progress and native archive. Check backward reading of unlabeled registries. Do not downgrade a registry containing labels to the old strict parser.
- Seven smart collections: local-only metadata, counts and overlap, seven civil day boundary, refresh, search/status/group/sort composition, reset, empty states and rotation.
- Single/batch label add/remove, limits, NFC normalization, duplicate and stale snapshots, global rename/merge across hidden items, target-existence race, file integrity after failed writes. Portable archives intentionally omit labels; verify old format with real import/export.
- Native mixed category selection, search, counts, missing-only add, preservation of existing pin/sort/timestamp, scoped removal, failed transaction rollback and deleted-category rejection. Verify original files and history remain intact.
- Narrow screen, large font, dark theme, TalkBack, navigation and process recreation. Regress RC14 backup and RC15 calendar/goal/privacy/widgets.

No actual device tests, APK verification, main merge, production release or new TTS work at freeze. Report the exact CI outcome and any fixes before promoting the candidate.
