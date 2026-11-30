# RC11-F — candidate acceptance

Base RC10: 737fc0e69ac393421a6c8148019a3827476f4eb9. RC9 CI passed. RC10 JVM and strict Lint gates passed; instrumentation compile and preview build pending at freeze. Reconcile any subsequent upstream fixes before promotion.

Automated gates: exact candidate checkout, Chinese localization, online reader and library resource audits, full JVM tests (3 new RC11 declarations), strict preview Lint, instrumentation compile (6 additional cache test declarations), shrink-enabled preview APK, exact-SHA artifact with checksum and commit record. Instrumentation compilation is not device execution.

Device gates (not run):
- Cache inventory across registered sources and changed configurations; directory-only entries, file and byte counts, distinct chapter counts, no LRU touch.
- Foreground range validation, sequential preparation, stop after current chapter, retry, partial failure, timeouts, source mutation and invalid content; verify final retained readable text and directory separately.
- Independent offline library, query/filter restoration, cached-only opening, missing directory/chapter, no network fallback, confirmed scoped cleanup, failure refresh, preservation of other books, bookmarks, progress and local files.
- Cache writes staged before eviction, invalid UTF-8, image-only chapters, duplicate directory URLs, shared 64 MiB / 512-file budget, temporary file overhead, eviction and rename failure.
- Regression of RC10 discovery and batch shelf, RC9 reader, RC8 library, RC7 source compatibility, local comic/novel imports, compatible preview upgrade.

Static audit: 24 added online resource keys; each referenced, no undefined or removed references. Locale keys and placeholders match. Cache is disposable, no permanent download or illustration completeness guarantee. No TTS, merge, public release or real-source/device acceptance claim. Preview retention 14 days.
