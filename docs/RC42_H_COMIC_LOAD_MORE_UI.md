# RC42-H — Per-Source Comic Load More UI

## Parent

- RC42-G branch: `feat/rc42g-css-comic-pagination`
- RC42-H branch: `feat/rc42h-comic-load-more-ui`

## User-visible behavior

- Initial comic search requests the first page from each selected source concurrently.
- Source sections retain the user's selection order and keep independent continuation handles.
- Each section exposes its own “Load more” action only when that source has a continuation.
- Loading another page affects only the selected source section; other sources keep their results and tokens.
- Results are appended after the engine's same-source cross-page deduplication.
- A failed continuation preserves the previous token and presents a retry action; already-loaded works remain available.
- A successful final page removes the action.
- Changing the query, selected sources, registry generation, or refreshing the source list clears all previous sections and continuation handles.
- Mihon results continue to resolve through their native `Manga` identities; custom CSS results continue through the existing workshop detail/chapter/image path.

## Implementation

- Added `ComicSourceEngine.searchPages()` to load selected sources concurrently while preserving source order.
- Updated the integrated comic discovery screen to store `ComicSourcePageResult` per source.
- Replaced the one-shot `search()` call with `searchPages()`.
- Added per-section continuation and retry controls.
- Added English, Simplified Chinese, and Traditional Chinese strings for load-more, retry, and loaded-result counts.

## Verification

- Engine-level tests cover concurrent first-page ordering, independent source continuations, and source isolation.
- The RC42-H workflow runs the JVM suite, strict Preview lint, Android instrumentation compilation, and exact-commit Preview APK with SHA-256 provenance.
- UI behavior still requires physical-device acceptance after a successful build.

## Scope boundary

This stage wires pagination into the existing integrated comic discovery UI. It does not change the novel Legado search flow, source installation/update management, or the reader page-turning implementation.
