# RC44 — Large offline comic library performance

## Parent
- Parent candidate: RC43-Z
- Parent branch: `feat/rc43z-library-audit-progress`
- Parent commit: `bd444a4402ec25fd0466dd7850cb5d77126cab2c`
- Candidate branch: `feat/rc44-virtualized-offline-library`

## Changes
- Move status filtering, search matching and sorting off the main thread using `Dispatchers.Default`.
- Keep the filtered/sorted result cached in Compose state and cancel obsolete filtering work through `LaunchedEffect`.
- Render a bounded window of 60 chapters at a time rather than composing every chapter in a large library.
- Add previous/next page navigation and a localized range/count indicator.
- Make “select visible” select only the currently rendered page; clear selection behavior remains unchanged.
- Clamp page indexes after filtering or catalog shrink so users never land on an empty out-of-range page.
- Keep work grouping scoped by source ID, source fingerprint and work key so identically named works from different sources are not merged.

## Tests
- 100,003-record paging boundary and order test.
- Page index clamp tests for negative/out-of-range page indexes.
- Empty library and invalid page size tests.
- Complete JVM unit suite, strict Preview lint, Android instrumentation compilation, Android 15 offline-store/comic pipeline emulator tests, exact-commit Preview APK build and SHA-256 provenance.

## Acceptance
- Initial page composes no more than 60 chapter rows.
- Search/filter/sort operations do not run on the UI thread.
- Switching filters/search/sort returns to page one.
- Selecting the current page selects no chapters from other pages.
- After deletion or refresh, the current page is clamped and remains populated when records remain.
- Existing audit, cancel, delete, offline reader, sort and search behavior remains intact.

## Scope note
This phase uses explicit bounded pagination rather than an unbounded lazy list because the library is currently embedded inside a vertically scrolling Expressive dialog body. Nesting a LazyColumn inside that parent scroll container would create unbounded measurement constraints. A later dialog-shell refactor can move the entire dialog body to a single lazy list without introducing nested scroll containers.
