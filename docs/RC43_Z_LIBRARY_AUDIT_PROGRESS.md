# RC43-Z — Offline library cancellable audit integration

## Parent
- Parent candidate: RC43-Y
- Parent branch: `feat/rc43y-cancellable-offline-audit`
- Parent commit: `f317ab7ea69d2c35c0e81786a8d7cd8a6ad2f7df`
- Candidate branch: `feat/rc43z-library-audit-progress`

## Objective
Unify the offline comic library manager with the cancellable, chapter-by-chapter audit introduced in RC43-Y. The library entry point must not fall back to the old synchronous audit path for large libraries.

## UI behavior
- Use `auditAndRepairCancellable` from the offline library manager.
- Display processed/total chapters, corrupt pages repaired and orphan files removed.
- Provide an explicit cancel action while the audit is active.
- Preserve completed repairs when the user cancels and refresh the catalog in a non-cancellable cleanup section.
- Preserve cancellation propagation when the dialog/composable is disposed for another reason.
- Prevent conflicting delete operations and manual refresh while auditing.
- Keep search, status filters, sorting, selection and offline reading available.

## Regression and validation
- Reuse RC43-Y store regression coverage for partial repair, cancellation and resume.
- Run the full JVM unit suite, strict Preview lint, instrumentation compilation, Android 15 offline-store/comic pipeline tests, exact-commit Preview APK build and SHA-256 provenance.
- Device acceptance: cancel from the central library screen, verify completed repairs remain, resume the audit, and confirm selection, deletion and offline reading still work after completion.

## Release gate
Keep PR #67 as a Draft child of RC43-Y / PR #66. Do not merge ahead of the dependency chain.
