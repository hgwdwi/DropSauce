# RC43-S — Streaming offline comic integrity and storage hardening

## Scope

RC43-S builds on RC43-R and strengthens the durable offline comic store at the point where the library decides whether a chapter is complete and where LRU eviction is planned.

## Changes

### 1. Offline catalog verifies committed bytes

`ComicOfflineChapterStore.listChapters()` previously counted a page as downloaded when the referenced file existed and its byte length matched the manifest. A same-length payload modification could therefore be shown as downloaded, and a chapter could appear complete until the reader attempted to open the page.

The catalog now streams each bounded payload through a fixed-size buffer and verifies:

- Exact byte count against the manifest
- SHA-256 digest against the committed page entry
- JPEG or PNG signature against the recorded MIME type
- Page URL fingerprint against the chapter catalog index

A page that fails any check is not counted as downloaded. A chapter with one invalid or missing page is not reported as complete. The reader's existing read path still performs its own validation and invalidates the failed page entry.

### 2. Bounded-memory verification

`listChapters()` and `auditAndRepair()` now verify committed page files through a fixed 16 KiB buffer instead of allocating a second byte array as large as each image. The verifier checks the initial file length, streamed byte count, SHA-256 digest and JPEG/PNG signature. A file that changes length while being read fails closed.

This keeps offline-library refresh and integrity repair bounded in temporary image memory, including when the library contains many high-resolution pages. Page reads still materialize the selected image because the reader needs its bytes for decoding.

### 3. Storage eviction is preflighted

The previous LRU capacity routine deleted eligible old chapters one by one and only then checked whether the remaining protected chapters plus the incoming write could fit. A batch with pinned chapters could therefore exhaust the budget after unrelated chapters had already been deleted.

The new routine first computes a complete eviction plan in memory. If all unprotected candidates together cannot satisfy both the byte budget and chapter-count limit, it throws before deleting any chapter. When the plan is feasible, it deletes only the minimum oldest-first candidate set needed to satisfy both limits.

### 4. Regression coverage

JVM tests cover:

- Same-length JPEG payload tampering is not counted as downloaded by the offline catalog.
- Multi-buffer image payloads are verified correctly by the streaming catalog and audit paths.
- `auditAndRepair()` removes same-length tampered pages while preserving other verified pages in the same chapter.
- A capacity request that cannot fit alongside protected batch chapters fails without evicting unrelated verified offline chapters.

Android instrumentation tests cover:

- A committed offline page remains readable after recreating the store against the app filesystem.
- Same-length payload tampering is not reported as a complete offline chapter after cold-store recreation.

## CI gate

The RC43-S workflow runs:

1. Complete JVM unit suite
2. Strict Android Preview lint
3. Android instrumentation test compilation
4. API 35 emulator tests for offline-store integrity, job-store cold start, scheduler recovery and the comic image pipeline
5. Exact-commit Preview APK build
6. APK SHA-256 and commit provenance
7. Test, emulator and lint diagnostics

## Explicit limits

- Catalog listing and integrity repair perform streamed SHA-256 verification with a fixed 16 KiB buffer. Callers should keep these operations off the main thread.
- The capacity preflight prevents predictable partial eviction when a request is impossible. A low-level filesystem deletion failure during execution of an otherwise feasible plan can still produce a partial eviction; the operation fails closed rather than claiming the write succeeded.
- Emulator coverage does not replace the RC43-Q physical-device force-stop, reboot, notification-cancellation and airplane-mode acceptance.
- No existing offline data is migrated or deleted by this change. The new integrity check only changes how the catalog counts existing page files.

## Release gate

Keep PR #60 in Draft until the full JVM, lint, instrumentation and exact-commit APK gates pass. Do not claim a physical-device result until RC43-Q is executed against the exact Preview APK and its evidence is reviewed.