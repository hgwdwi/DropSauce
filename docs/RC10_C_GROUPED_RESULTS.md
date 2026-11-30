# RC10-C — grouped batch search results

The existing explicit first-page batch report now supports grouped-by-book and grouped-by-source presentation. Grouping is local only: exact NFKC/case/whitespace-normalized title plus nonempty normalized author, with transient variable-dependent and unknown-author entries kept separate. Repeated source/book URL pairs are deduplicated; distinct URLs and sources remain explicit choices. No automatic edition merge, source switching, progress transfer, extra source query or cover request.

Sort grouped results by title match (exact/prefix/substring/other), title or distinct source count. Stable ties preserve report ordering. The report displays group/entry counts, per-source probe status, latest chapter metadata if supplied, and numbered source entries. The existing source fingerprint revalidation is shared across both modes before fetching a directory. First-page and network caps remain unchanged. The count of distinct sources is not a quality ranking.

Four new JVM test declarations and ten new localized keys. Device gates: mode switching, sort, duplicate/same-title/conflicting-author groups, source provenance, old report after cancellation, explicit selected entry, changed source, empty/failed/timeout report, pagination, long names and accessibility. No Gradle or device verification yet.
