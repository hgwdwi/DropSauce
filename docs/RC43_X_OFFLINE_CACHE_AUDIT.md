# RC43-X — Offline comic cache audit entry point

## Scope

RC43-X exposes the existing offline-store integrity audit as an explicit user action in the comic reader. The audit runs against the complete offline comic store, not only the currently open chapter.

## Reader behavior

- Add a "Verify and repair files" action to the online comic reader's offline-download panel.
- Run the full audit on Dispatchers.IO; disable the action while an offline chapter download or audit is active.
- Show an in-progress state, a localized error state, and the audit summary.
- Refresh the current chapter's offline snapshot after a successful audit so corrupt pages removed by the audit are reflected in the UI.
- Do not silently run a full-library audit during reader startup or page navigation.

## Audit semantics

The store's existing audit verifies committed page payloads with bounded streaming hashes and image signatures, removes corrupt page references and orphan files, and leaves unreadable manifests untouched. The UI reports scanned chapters, verified pages, removed corrupt pages, removed orphan files and unreadable manifests. A corrupt page payload is counted only as a corrupt page, not double-counted as an orphan when its manifest reference is removed.

## Regression coverage

Android 15 instrumentation verifies that:
- A same-length tampered payload is removed.
- A valid sibling page remains readable.
- An orphan file is removed.
- A second audit is idempotent and reports no additional repairs.

The existing JVM suite continues to cover corrupt-page repair, orphan cleanup, unreadable-manifest preservation and streaming verification.

## Validation

The exact-commit workflow runs the complete JVM suite, strict Preview lint, instrumentation compilation, Android 15 offline-store/comic pipeline tests, exact-commit Preview APK build, SHA-256 provenance and diagnostics upload.

## Release gate

Keep PR #65 as a Draft child of RC43-W / PR #64. Do not merge ahead of the parent chain. Device acceptance must verify the audit action remains responsive during normal reading, cannot race an active download, and reports repairs without deleting valid chapters.
