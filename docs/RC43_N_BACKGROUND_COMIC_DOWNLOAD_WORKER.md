# RC43-N — Persistent background comic download worker

## Parent chain
- RC43-L: PR #53
- RC43-M: PR #54
- Candidate branch: `feat/rc43n-background-comic-download-worker`
- Branch base: RC43-M candidate `3c476ec97d1db21bcf3bcdb7a7dbb6356e7d9bf5`

## Objective
Move the RC43-M sequential multi-chapter queue out of the dialog lifecycle and into Android WorkManager. A queued download must continue when the dialog closes, survive process death, and be resumable without refetching verified pages.

## Implementation status
- Durable JSON job store, source-scope fingerprinting, UUID-only WorkManager input, unique scheduler, foreground worker and persistent job controls are implemented on the RC43-N branch.
- The batch coordinator now exposes a suspending progress callback so WorkManager progress and durable job state can be written in order.
- Unit and Android cold-start tests cover job persistence, retry state, cancellation state, source fingerprint mismatch and preservation of offline page assets.
- CI, Android 15 process-restart validation and physical-device verification are still required; this branch is not a release candidate yet.

## Existing building blocks
- `ComicOfflineBatchDownloadCoordinator`: stable chapter ordering, just-in-time page loading, per-chapter failure isolation, cancellation propagation and LRU pinning.
- `ComicOfflineChapterStore`: atomic page files, SHA-256 validation, durable chapter catalog, resume-by-verified-page.
- `ComicSourceRegistry`: rebuilds the source-neutral engine and checks enabled custom CSS sources before every operation.
- `MangaWorkshopRegistry`: authoritative enabled-source registry under `noBackupFilesDir/manga-workshop`.
- Existing Hilt WorkManager integration: `DownloadWorker`, `CoroutineWorker`, foreground notifications, unique work, `getWorkInfosByTagFlow`, and `NonCancellable` cleanup.

## Persistence design
WorkManager `Data` is limited and must not contain a raw source JSON, headers, cookies, or a potentially oversized chapter list. It will contain only an opaque UUID job ID.

A bounded atomic JSON job record under `noBackupFilesDir/comic-offline-jobs` will hold:
- UUID job ID and registry source UUID.
- Source-scope SHA-256 fingerprint, not the raw source configuration.
- Work URL and title.
- Ordered chapter title, URL and ordinal records (maximum 100). URLs are required to resume the selected queue and stay only in app-private `noBackupFilesDir` job metadata; they are not copied into WorkManager input/progress Data or notifications.
- State: QUEUED, RUNNING, SUCCEEDED, PARTIAL_FAILURE, CANCELLED or FAILED.
- Aggregate progress, safe failure titles/types, creation and update timestamps.

Every write uses a temporary file, fsync and atomic replacement. Validate UUIDs, URLs, lengths, counts and a per-job file-size cap on both read and write. A corrupt job must be reported as unavailable; it must never be used to construct a request.

## Worker contract
- Hilt-assisted `CoroutineWorker`; input contains only job UUID.
- Unique work name per job, `ExistingWorkPolicy.KEEP` on initial enqueue. The job store also rejects two simultaneously active queues for the same source/work, avoiding duplicate page requests.
- Unmetered network by default (to avoid unexpected mobile-data use) and storage-not-low constraints.
- Foreground notification with a data-sync service type and a cancel action.
- Rebuild the source engine on each worker start; require the source still exists and is enabled.
- Recompute the source-scope fingerprint and reject changed source configuration before network access.
- Load chapter pages just-in-time, then call the existing batch coordinator and page store.
- Persist progress durably and publish small WorkManager progress `Data`; throttle updates to avoid one database write per image.
- A process restart re-enters the worker and the coordinator skips pages that pass integrity verification.
- The worker propagates `CancellationException` without marking the durable job CANCELLED, because WorkManager also uses cancellation when constraints become unmet or work is stopped for rescheduling. The scheduler reconciles the final `WorkInfo` state: a confirmed CANCELLED request marks the job CANCELLED; a rescheduled/active request keeps the job resumable. Verified pages remain intact in either case.
- Full completion returns success; chapter-level failures return failure with a durable PARTIAL_FAILURE record so the user can explicitly retry.
- Retry uses the same job UUID and queue; WorkManager replaces only a finished/cancelled unique work chain. Existing verified pages are reused.

## UI integration
- Replace RC43-M's dialog-scoped coroutine with scheduler enqueue.
- Observe the tagged WorkManager jobs and combine them with durable job records.
- Show queued/running/paused-by-constraints/succeeded/partial-failure/cancelled states.
- Provide Stop, Retry and Remove actions with state-aware enablement. Removing history deletes only the job record, never offline page assets.
- Keep per-page offline catalog records as the source of truth; the job record is orchestration metadata only.
- A closed dialog must not cancel work. Fragment/view lifecycle must not own the worker coroutine.

## Failure and safety rules
- Never persist raw source credentials or headers in WorkManager input, notifications or progress Data.
- Source removal/disablement or source-scope fingerprint mismatch stops the job before fetching pages. A fingerprint mismatch is non-retryable for that job; the user must create a new queue against the updated source.
- Cancellation is never converted into a chapter failure.
- Chapter-level exceptions remain isolated; later chapters continue.
- Storage budget exhaustion is visible as a failed chapter; pinned chapters are not evicted to make room.
- Delete job metadata only after the associated WorkManager request is finished/cancelled.
- Keep a bounded retention policy for finished job records; do not delete offline page data when removing job history.

## Required tests
1. Job store atomic create/read/update/reopen and UUID/path validation.
2. Oversized/corrupt JSON and invalid chapter records rejected.
3. Source configuration fingerprint mismatch prevents engine page requests.
4. Duplicate enqueue with KEEP creates one active work item.
5. Cancellation persists CANCELLED and retains verified page files.
6. Simulated process restart re-runs the worker and fetches only missing pages.
7. Partial chapter failure records failure and explicit retry completes the remaining pages.
8. Removing job metadata does not delete offline chapter data.
9. Foreground notification action cancels the exact work UUID and reconciliation records CANCELLED only after WorkManager confirms the terminal state.
10. A temporary network/storage constraint loss does not convert the durable job to CANCELLED; WorkManager resumes the same request and verified pages are reused.
11. Android 15 emulator cold-start test verifies WorkManager recovery after process recreation.

## Release gate
RC43-N must remain a draft child of RC43-M until PR #54 is accepted. Require complete JVM tests, strict Preview lint, Android instrumentation compilation, Android 15 emulator process-restart test, exact-commit Preview APK and iQOO Neo9 validation. No automatic merge or production release.
