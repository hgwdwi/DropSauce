# RC10-F — candidate acceptance

Base RC9: 208a3eac71789ce1521d5fc198d63acbad6dc677. RC8 CI passed. RC9 JVM and strict Lint gates passed; instrumentation compile and preview build pending at freeze. Reconcile any later upstream fixes before promotion.

Automated gates: exact candidate checkout, Chinese localization, online reader and library resource audits, all JVM tests (12 new RC10 declarations), strict preview Lint, instrumentation compile, shrink-enabled preview APK and exact-SHA artifact with SHA256SUMS and COMMIT. No merge or public release.

Manual device gates (not run):
- Source metadata filter, group and static status, restoration, source selection cap, hidden choices, clear, source fingerprint revalidation and explicit network search.
- Aggregated title/author groups, missing/conflicting authors, transient seeds, duplicate pairs, all sort modes, explicit entry selection, source provenance, failure/timeout and cancellation, previous report notice.
- Online shelf multi-select, visible selection, hidden counts, batch group/ungroup/remove, cancellation, stale snapshot rejection, atomic registry replacement. Preserve local files, reading progress, bookmarks and caches.
- Source cache/cookie/source removal confirmation, stale registry guard, cleanup failure and reload, redacted errors, TalkBack and narrow screens. Source registry mutation and cache cleanup are separate operations; cleanup failure may leave residual data.
- Regression of RC9 reader, RC8 shelf, RC7 compatibility, local comic/novel import and reading, compatible preview upgrade.

Static comparison: 37 added online resource keys, all referenced by changed Kotlin files; no undefined or removed online references. Locale keys and format placeholders match. Real-source reliability and device behavior remain unverified. Preview artifacts retained 14 days; subsequent development is independent, not an acceptance claim.
