# RC43-Y — Cancellable offline comic audit

## Parent
- Parent candidate: RC43-X
- Parent branch: `feat/rc43x-offline-cache-audit-ui`
- Parent commit: `d2045aeab733eb783cf07b75a486b0040ea866a8`
- Candidate branch: `feat/rc43y-cancellable-offline-audit`

## Objective
Make full offline-library integrity audits observable and cancellable for large libraries without losing repairs already completed.

## Store behavior
- Keep the synchronous audit API for maintenance callers and existing tests.
- Add a suspendable audit path that snapshots the chapter directory list, sorts it deterministically, and processes one chapter per IO transaction.
- Emit progress after each chapter, including processed/total chapters and accumulated repair counts.
- Observe coroutine cancellation between chapters. A chapter's manifest repair and orphan cleanup stay atomic under the store guard; already completed repairs remain committed.
- Re-running the audit verifies the remaining chapters and is idempotent.

## Reader behavior
- Show chapter scan progress and repair counts while the audit runs.
- Provide a cancel action while the scan is active.
- On cancellation, refresh the currently open chapter snapshot in a non-cancellable cleanup section, then preserve normal coroutine cancellation semantics.
- Keep audit state across chapter navigation because the audit covers the complete offline library.
- Localize progress, cancellation and action strings in English, Simplified Chinese and Japanese.

## Regression coverage
A JVM test corrupts two chapters, cancels after the first chapter is repaired, verifies the second remains untouched, resumes the audit, and verifies the second repair completes. It also asserts deterministic progress ordering and repair counts.

## Validation
Run the full JVM suite, strict Preview lint, instrumentation compilation, Android 15 offline-store/comic pipeline tests, exact-commit Preview APK build, SHA-256 provenance and diagnostics upload.

## Release gate
Keep PR #66 as a Draft child of RC43-X / PR #65. Do not merge ahead of the dependency chain. Device acceptance must verify that cancellation is responsive, completed repairs remain valid, a resumed audit completes, and reading/download actions remain usable.
