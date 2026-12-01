# RC14-F — backup candidate acceptance

Candidate lineage: RC13 freeze 2f3dce69fb0bd92c3ea7bf1f1b2d8da26f29347b. RC13 branch head 96cb8c1d74f215fe2959587ceedd54c28c922f6a has two later changes. Compared both changed files: SingleMangaImporter.kt blob is identical; all nonblank Japanese resource lines from RC13 are present in RC14, which also adds backup strings. No merge required for these two changes. Reconcile any subsequent upstream fixes before promotion.

Exact-SHA verification: inherited localization/resource audits, full JVM tests (nine new backup test declarations), strict preview lint, Android instrumentation compilation, preview APK, SHA256SUMS.txt and COMMIT.txt. Instrumentation compilation does not imply execution. CI results and device acceptance are pending.

Device acceptance matrix (not executed):
- Native manual backup: inspect selected ZIP sections and index; dependency constraints, empty selections, cancellation, rotation, excluded source settings and optional app settings.
- Legado: explicit opt-in, shelf/progress/bookmarks round trip, exact source fingerprint, unsafe URL omission, missing source, existing records win, repeat restore, record limits; no source rules, cookies or credentials exported by this section.
- Restore review: valid indexed and legacy archives, future version, malformed JSON, duplicate names, path-like entries, CRC/truncation, compressed/expanded limits, provider mutation between review and restore, explicit acknowledgement and dependency checks.
- Failure and cancellation: private staging cleanup, stale versus active/unrelated files, denied provider access, partial destination writes, restore interrupted before and after application, periodic retention only after successful publication.
- Regression: RC13 local reader, RC12 import, RC11 offline library, online novel and comic flows, prior preview upgrade. Verify no original files deleted or uploaded automatically.

Use disposable fixtures and a separate test profile/device for destructive or interruption scenarios. Capture exact SHA, app version, Android/device version, observed result and evidence for each gate. No whole-restore rollback, destination transaction, read-back verification, encryption, authenticity signature or complete anonymization is claimed. No merge, release or TTS. Preview artifact retention: 14 days.
