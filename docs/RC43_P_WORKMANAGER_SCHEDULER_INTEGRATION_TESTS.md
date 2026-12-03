# RC43-P — WorkManager scheduler integration coverage

## Parent chain

- RC43-M: PR #54.
- RC43-N: PR #55, based on RC43-M.
- RC43-O: PR #56, based on RC43-N.
- RC43-P branch: `feat/rc43p-workmanager-integration-tests`, based on the RC43-O candidate.
- RC43-P is a draft child of RC43-O. Keep the dependency chain intact; do not merge ahead of its parent.

## Objective

Add Android instrumentation coverage for the actual `ComicOfflineBatchDownloadScheduler` reconciliation path, not only its pure decision policy.

## Changes

- Adds `androidx.work:work-testing:2.12.0` to Android instrumentation dependencies, aligned with the repository's WorkManager runtime version.
- Adds `ComicOfflineBatchDownloadSchedulerInstrumentedTest`.
- Verifies reconciliation adopts an existing ENQUEUED unique-work request without creating duplicate active work.
- Verifies reconciliation recreates a WorkManager request for a durable QUEUED job when the corresponding unique-work history is absent.
- Adds the new instrumentation test class to the Android 15 CI emulator gate.
- Aligns scheduler class visibility with its injection from the public application class; methods exposing internal job-record types remain internal.

## Test semantics and limitations

The WorkManager testing helper uses an in-memory WorkDatabase. These tests exercise the scheduler, unique-work policy, durable job metadata and recovery branch, but they do not prove that the production WorkManager database survives process death or reboot.

Real process-kill, force-stop, reboot, notification and OEM background-policy validation remain separate physical-device acceptance work. Do not describe the test helper as a real process-death simulation.

## Acceptance

- Full JVM suite passes.
- Strict Preview lint passes.
- Instrumentation test sources compile.
- Android 15 emulator passes the comic page pipeline, durable job-store cold-start and scheduler recovery/idempotency tests.
- Exact candidate Preview APK is produced with SHA-256 provenance.
- Parent PRs #54, #55 and #56 are accepted before this PR is merged.
