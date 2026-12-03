# RC43-O — Comic background worker recovery hardening

## Parent chain and branch discipline

- RC43-M: PR #54, still Draft at the time RC43-O was opened.
- RC43-N: PR #55, still Draft at the time RC43-O was opened.
- RC43-N base commit: `e07dd80681a4bab5fca5cb1d273ced8b6e870277`.
- RC43-O branch: `feat/rc43o-worker-recovery-hardening`.
- RC43-O is a draft child of RC43-N. Do not merge or release it before the parent chain is accepted.

## Objective

Harden the recovery boundary between the durable comic job record and Android WorkManager. Recovery must adopt an existing active request, preserve confirmed cancellation, surface an unexpected terminal mismatch, and only enqueue a replacement when the recorded request is missing.

## Changes in this increment

- Extracted WorkManager reconciliation decisions into `ComicOfflineBatchRecoveryPolicy.kt`.
- Scheduler recovery now delegates to the policy rather than mixing decision logic with file persistence and WorkManager operations.
- App startup launches reconciliation on an IO dispatcher through a lazy Hilt provider, repairing the persist-before-enqueue crash window without requiring the user to reopen the manga source dialog. Cancellation is rethrown; other failures are logged without crashing startup.
- Added JVM coverage for RUNNING, ENQUEUED, BLOCKED, CANCELLED, FAILED and SUCCEEDED request states.
- Added regression coverage proving an active request wins over a stale terminal request ID. This prevents a replaced/updated unique-work chain from being incorrectly marked cancelled or failed.
- Added an RC43-O CI workflow that runs the full JVM suite, strict Preview lint, instrumentation compilation, Android 15 comic pipeline/job-store tests and an exact-commit Preview APK with SHA-256 provenance.

## Recovery decision contract

1. If any WorkManager request is active (ENQUEUED, RUNNING or BLOCKED), keep it and adopt its request ID.
2. If no request is active and the recorded request is CANCELLED, mark the durable job CANCELLED.
3. If no request is active and the recorded request is FAILED or SUCCEEDED while the durable job is still QUEUED/RUNNING, mark a worker-state mismatch as FAILED.
4. If the recorded request is absent or no longer present in WorkManager history, enqueue a replacement using the existing unique-work name and KEEP policy.
5. A terminal durable job is not reconciled by this loop.

## Explicit test boundaries

The new JVM tests validate the deterministic recovery policy only. They do not simulate an Android process kill, force-stop, reboot, or prove that WorkManager's production database survives those events on an OEM device.

The existing Android 15 emulator gate still validates the comic page pipeline and job-store cold-start. Real WorkManager process-death/reboot recovery and notification cancellation remain separate acceptance items for a later increment and for physical iQOO Neo9 testing.

## Release gate

- Full `:app:testGithubDebugUnitTest` passes.
- Strict `:app:lintGithubPreview` passes.
- Android instrumentation compilation passes.
- Android 15 emulator comic pipeline and job-store cold-start tests pass.
- Preview APK is built from the exact candidate commit and accompanied by a SHA-256 manifest.
- No merge or production release until PR #54 and PR #55 parent-chain acceptance, full WorkManager lifecycle validation, and physical-device testing are complete.
