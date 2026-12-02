# RC43-C — Bidirectional bounded comic prefetch

## Parent
- RC43-B branch: `feat/rc43-comic-page-disk-cache`
- Parent commit: `dad8bb92651e93edeb8d0630e1b23f8d99650514`
- RC43-C branch: `feat/rc43c-bidirectional-prefetch`

## Behaviour
- Keep both directions opt-in; default remains no prefetch.
- Let the reader independently enable following-page and previous-page prefetch.
- Let the reader choose one shared depth of 1, 2, or 3 pages, applied to each enabled direction.
- Fetch targets nearest-first, previous pages then following pages.
- Execute prefetch loads sequentially; at most one prefetch request is in flight.
- Cancel the current prefetch coroutine when chapter, current page, direction, or depth changes.
- Restrict targets to the current chapter's already extracted and consented page list.
- Keep the existing bounded bitmap LRU and RC43-B disk cache. No chapter traversal or automatic retries are added.

## Tests
- Nearest-first ordering.
- Chapter boundary clipping.
- Independent zero-depth direction.
- Maximum depth validation.
- Sequential runner concurrency ceiling.

## CI

The RC43-B verification workflow is extended to accept pull requests targeting the RC43-B branch, so this stacked RC43-C pull request is tested on its exact merge candidate. It runs the complete JVM unit suite, strict Preview lint, instrumentation compilation, and Preview APK build with SHA-256 provenance.
