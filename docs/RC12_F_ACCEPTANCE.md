# RC12-F — candidate acceptance

Base RC11 d3dc834f56c94cdbe7d3278efab8c386fa035a8f. RC10 CI passed. RC11 JVM and strict Lint passed; instrumentation compile and preview build pending at freeze. Reconcile subsequent upstream fixes before promotion.

Automated gates: exact candidate checkout, localization and resource audits, full JVM tests (16 new RC12 declarations), strict preview Lint, instrumentation compile, shrink-enabled preview APK and exact-SHA checksum artifact. Instrumentation compilation is not device execution. Static audit: 18 new import strings per locale, matching keys/placeholders, every added key referenced, no undefined import references.

Manual device gates (not run):
- Mixed document selection, repeated URI, selection cap, unsupported/unreadable/path-like names, deselection, cancellation, provider permission changes, rotation and narrow layout.
- TXT actual encoding preview, BOM precedence, GB18030 fallback, explicit Japanese encodings, malformed/oversized documents, section titles, confirmation; other selected documents and folders are not previewed.
- Archive staging, duplicate byte reuse within one destination directory, different same-name editions, original preservation, CBR conversion, missing EPUB entries, ComicInfo metadata and index precedence.
- Sequential batch progress and result counts, partial failures, notification permission, cancel routing, cancellation around commit, low space, 1 GiB compressed input limit, process-death redelivery and manual retry.
- Regression of folder imports, local comic/novel reading, reader and online/offline library, preview upgrade.

Known limits: no semantic or cross-directory deduplication, no TXT generated-output dedup, no persisted task queue, no decompression output quota or folder-copy reserve, and no automatic retry. No TTS, merge, public release or device acceptance claim. Preview retention 14 days.
