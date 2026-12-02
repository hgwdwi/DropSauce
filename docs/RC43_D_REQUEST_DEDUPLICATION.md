# RC43-D — Comic page request de-duplication and cancellation safety

## Parent
- RC43-C branch: `feat/rc43c-bidirectional-prefetch`
- Parent commit: `831b938ba623d4fe42abca423afabeb35dd794fc`
- RC43-D branch: `feat/rc43d-comic-request-dedup`

## Implementation
- Reuse the existing `IllustrationLoadGate`; do not introduce detached request jobs or a second coordination subsystem.
- Derive a stable per-page request key with `ComicPageCacheKey.create(page, cacheScope)`, including source identity, chapter URL, page URL, page index, and source configuration scope.
- Move both memory-cache and disk-cache lookup inside the per-page gate. A queued waiter rechecks the caches after the active miss completes, preventing duplicate network fetches for the same page.
- Different pages remain independent.
- Bound concurrent image decodes to two per reader via the existing gate's decode semaphore.
- Cancellation remains owned by the requesting coroutine. Cancelling a prefetch releases its key; a waiting foreground request can proceed and retry if necessary.
- Exceptions release gate state and do not poison subsequent retries.
- Keep RC43-C prefetch defaults, depth limits, sequential scheduling, disk-cache budgets, and chapter boundaries unchanged.

## Tests
- Concurrent same-page cache misses perform one network request and reuse the first successful cache write.
- Cancelling a prefetch waiter does not strand the foreground waiter.
- A failed request releases its key and can be retried.

## Verification
- Run the full JVM unit suite, strict Preview lint, Android instrumentation compilation, and exact-commit Preview APK build.
- Physical-device cancellation and rapid-page-flip testing remains required before release.
