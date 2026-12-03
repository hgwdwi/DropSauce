# RC43-M — Multi-chapter offline download queue

## Parent chain
- RC43-L: [PR #53](https://github.com/hgwdwi/DropSauce/pull/53)
- Parent branch: `feat/rc43l-offline-library-management`
- Parent commit at branch creation: `da6a6ec4cec0cbd8d5e78bcb6ca6ff057ba1ba0b`
- Candidate branch: `feat/rc43m-multi-chapter-download-queue`

## User workflow
- In an opened custom CSS comic work's chapter list, select up to 100 visible chapters.
- Increase the visible chapter range in steps; the UI caps batch selection at 100 chapters.
- Confirm the selected work and chapter count before any page requests begin.
- Run a single sequential queue; display chapter/page progress, downloaded bytes, completed count, and failed chapter titles.
- Stop the active queue from the UI. The active coroutine is cancelled; already verified page files and catalog metadata remain.
- After stopping a queue, the offline-library catalog is refreshed even though the coroutine is cancelled.
- To resume after interruption or process recreation, reopen the same source/work and select the same chapters. Verified pages are checked and skipped.

## Coordinator contract
- One work and one source configuration per batch; mixed-work and duplicate chapter selections are rejected before network access.
- Chapters are sorted by their source-provided ordinal.
- Page lists are loaded just-in-time per chapter so source adapters with bounded page-reference state are not invalidated by preloading a whole work.
- Each chapter is registered in the offline catalog before page transfer.
- All selected chapter directory IDs are pinned for the duration of the batch so later queue entries cannot evict earlier selected chapters through the store's LRU capacity policy. If the storage budget cannot hold another pinned chapter, that chapter fails explicitly rather than silently deleting an earlier queue result.
- Existing `ComicOfflineDownloadCoordinator` verifies and skips completed pages, persists each newly fetched page, and preserves partial progress on cancellation.
- A non-cancellation failure is isolated to that chapter; later chapters continue. Failures report only the chapter title and exception type, not raw URLs, headers, or exception text.
- Limits: 100 chapters per batch, 50,000 total pages per batch, 10,000 pages per chapter.

## Scope and limitations
- The queue is currently a foreground, in-dialog coroutine, not a WorkManager background job.
- Queue selection/order is not persisted as a separate job record. Offline page data and per-chapter metadata are durable; resume requires selecting the same chapters again.
- A source must remain enabled and its configuration must match the offline cache scope to resume the same pages.
- This phase adds batch operations for the custom CSS manga-workshop source. Mihon/other adapters are not wired to this UI yet.

## Tests
- Ordinal ordering and sequential page persistence.
- One chapter failure does not prevent later chapters from completing.
- Cancellation preserves verified pages; a second attempt fetches only missing pages.
- Mixed-work queue rejected before loading any page lists.

## Verification and release gate
- Full `:app:testGithubDebugUnitTest`.
- Strict `:app:lintGithubPreview`.
- Android instrumentation compilation and API 35 emulator comic image-pipeline regression.
- Exact-commit Preview APK with SHA-256 provenance.
- Draft PR until RC43-L is accepted, all M CI checks pass, and iQOO Neo9 testing validates selection, sequential queueing, cancellation/resume and offline library entries.
