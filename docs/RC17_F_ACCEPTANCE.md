# RC17-F — exact candidate verification and acceptance

RC17 is based on RC16 candidate 16df2ca365d47b2882a02ec3781db0dc4b33913c. Current upstream RC16 e9218a63277a77874f0fa0a1ec216fc65c500333 differs in history by one repair commit; the repaired Android test blob e04282b906042e3c04805f0001d4419814b49ef5 is identical in RC17. Upstream content reconciliation is not a history merge. RC16 repair CI run 46563049817 was still executing unit tests during preflight. RC15 run 46560789706 succeeded, preview artifact 15446481532 exists; no device execution confirmed.

RC17 adds scripts/audit_rc17_ui.py to the inherited RC15/RC16 pipeline. It checks all RC17 UI resource references and matching locale placeholders, shared library dimensions and 48dp touch target, nine retained local shelf binding IDs, and four named RC17 JVM test declarations. The static gate does not execute those tests. Full Gradle JVM tests, strict preview lint, Android instrumentation APK compilation and universal preview packaging remain mandatory. Exact head SHA, COMMIT.txt, SHA256SUMS.txt and preview APK are uploaded for 14 days only after prior gates pass. Draft PR is for verification only.

Device acceptance pending:
- Local shelf and online shelf hierarchy, smart/advanced filters, search and reset, selected labels, resume and stale-entry rejection, source/offline menu, hidden batch selection.
- Online novel, native EPUB and comic navigation on 320dp/large fonts, landscape, foldables; chapter/page jumps, cached-only behavior, back/flush, progress persistence and gestures.
- APP theme returning from fixed reader colors, paper/dark/OLED/green swatches, preview typography, paragraph spacing, actual contrast including disabled controls and overlays.
- Responsive calendar width boundary, 48dp grid, date picker, past/current month, future dates, rotation, TalkBack order and selected states.
- Upgrade and regression across RC14 backup, RC15 reading statistics, RC16 library edits; verify RC16 Room instrumentation tests on device, not merely compile.

No device screenshots, visual acceptance, actual instrumentation execution or RC17 APK yet at freeze. No production release, main merge, new schema or TTS. RC18 will focus on measured startup, library, cache and memory performance, retaining existing behavior and acceptance gates.
