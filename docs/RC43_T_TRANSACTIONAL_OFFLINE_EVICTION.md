# RC43-T — Transactional offline comic eviction and recovery

## Scope

RC43-T hardens the durable offline comic store's LRU eviction boundary. It builds on RC43-S without changing the offline manifest schema, page payload format, source identity, or reader APIs.

## Changes

### 1. Stage the complete eviction plan before commit

- Preserve the existing full preflight calculation for byte and chapter-count limits.
- Move every selected victim directory into a hidden transaction directory under the offline store using same-filesystem atomic directory moves.
- Keep the original chapter directory names so rollback can restore them exactly.
- Write a durable `COMMITTED` marker only after every victim has been staged successfully.
- If staging or commit-marker creation fails, restore staged chapters in reverse order and propagate the original failure.
- During committed cleanup, delete staged chapter directories before removing the commit marker. If cleanup is interrupted, the marker remains so recovery continues deleting rather than restoring partially deleted data.

### 2. Recover interrupted transactions

On store construction and before a new capacity operation:

- An uncommitted transaction is rolled back by moving its staged chapter directories back to the catalog.
- A committed transaction is cleanup-only; its staged data is deleted.
- If recovery cannot safely restore or clean a transaction, fail closed instead of continuing a write against ambiguous storage state.
- Hidden transaction directories are excluded from chapter listing, chapter counts, and quota calculations.

### 3. Regression coverage

JVM tests cover:

- A failure while staging the second LRU victim restores the first victim and leaves both offline chapters readable.
- An uncommitted transaction left by simulated process death is rolled back when the store is reopened.
- A committed transaction left by simulated process death is cleaned when the store is reopened.
- Existing capacity preflight, integrity, resume and source-isolation tests remain in the full suite.

## CI gate

The RC43-T workflow runs:

1. Complete JVM unit suite
2. Strict Android Preview lint
3. Android instrumentation test compilation
4. API 35 emulator tests for offline-store integrity, job-store cold start, scheduler recovery and comic image pipeline
5. Exact-commit Preview APK build
6. APK SHA-256 and commit provenance
7. Test, emulator and lint diagnostics

## Explicit limits

- Atomic directory moves require the transaction directory and chapter directories to reside on the same filesystem; the implementation stages transactions inside the offline store root to preserve that property.
- A failure while deleting a transaction after its commit marker is durable leaves a committed cleanup record. The current operation fails closed; the next store open retries cleanup.
- This JVM/emulator coverage does not replace physical iQOO Neo9 validation of force-stop, reboot, notification cancellation, background continuation and airplane-mode reading.
- No offline manifest schema or existing page payload is migrated.

## Release gate

Keep PR #61 as a Draft child of PR #60. Do not merge ahead of RC43-S, and do not claim physical-device acceptance until the exact Preview APK is exercised on the target phone and its evidence is reviewed.
