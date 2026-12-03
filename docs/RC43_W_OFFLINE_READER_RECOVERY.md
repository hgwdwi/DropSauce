# RC43-W — Offline reader recovery and integrity consistency

## Scope

RC43-W closes the gap between the offline chapter catalog's saved reading checkpoint and the actual verified page payloads. A saved page index is only a preference: it must never cause the reader to checkpoint a missing or corrupt page, and an offline reader should resume at the nearest intact page when the saved page is unavailable.

## Store changes

- Add `findNearestVerifiedOfflinePage(chapterId, preferredIndex)`, which checks page URL fingerprints, bounded file metadata, streamed SHA-256 and JPEG/PNG signatures without allocating full image payloads.
- Search by distance from the saved page; ties prefer the earlier page for deterministic behavior.
- Remove corrupt, missing or stale entries encountered during resume lookup using the same manifest invalidation path as normal offline reads.
- Make `checkpointOfflinePage` reject missing, corrupt or URL-fingerprint-mismatched page payloads. A checkpoint is committed only for a page that is still verified on disk.

## Reader changes

- Validate the saved offline page before starting the initial image load.
- If the saved page is unavailable, resume at the nearest verified page rather than opening a guaranteed error state.
- Gate the initial offline load until resume validation finishes.
- Persist reading progress only after the selected page has loaded and passed integrity verification.
- Scope the loaded preview state to the chapter and cache scope so an old chapter's preview cannot be mistaken for the new chapter's page.

## Regression coverage

JVM tests cover:
- Intact preferred page is retained.
- Corrupt preferred page is invalidated and the nearest verified page is selected.
- Equal-distance fallback is deterministic.
- Missing/corrupt page cannot advance the saved checkpoint.
- A checkpoint that would exceed the storage budget never evicts an unrelated offline chapter.
- No valid page returns no resume target.

Android 15 instrumentation repeats corruption, resume selection and checkpoint rejection against the actual app filesystem.

## Validation

The exact-commit workflow runs the complete JVM suite, strict Android Preview lint, instrumentation compilation, Android 15 offline-store/comic pipeline tests, exact-commit Preview APK build, SHA-256 provenance and diagnostics upload.

## Release gate

Keep PR #64 as a Draft child of RC43-V / PR #63, itself based on RC43-U / PR #62. Do not merge ahead of the parent chain. Emulator tests do not replace physical iQOO Neo9 force-stop, reboot, background-download, notification-cancellation, chapter-resume and airplane-mode acceptance.
