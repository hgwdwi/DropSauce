# RC42-F — Comic Search Pagination and Filter Contract

## Parent

- RC42-E branch: `feat/rc42e-unified-comic-discovery`
- RC42-E base commit: `0da0cb6fa71802f8cdf7165214db3a1f0435cc90`
- RC42-F branch: `feat/rc42f-comic-search-pagination`

## Goal

Extend the independent Comic Source Engine so a source can expose additional search pages and supported filters without coupling the engine to Legado, Mihon, or a particular UI. Existing first-page adapters must remain source-compatible during migration.

## Contract decisions

1. A page request is scoped to one source ID and one normalized query. A continuation token must never be replayed against another source or query.
2. Tokens are opaque to the engine. The engine validates only non-blank input and a strict maximum length; adapters own token interpretation and must not treat a token as an arbitrary URL.
3. A source advertises `PAGINATION` only when it can produce a real continuation token. Sources without it return no next token and remain usable for first-page search.
4. Filters are source-owned typed descriptors. The UI may render only filters explicitly declared by that source; unsupported filters must not be silently forwarded.
5. Page size, result count, and token size are bounded. Duplicate works are deduplicated only within the same source identity; results from different sources are never cross-merged.
6. A failed or timed-out continuation request affects only that source section. Parent coroutine cancellation must still propagate.
7. Search results retain the source ID and native identity needed by the existing details/reader flow. Pagination must not recreate a work using a different identity key.
8. Refreshing the source registry, disabling a source, changing the query, or changing its filter set invalidates its outstanding continuation token.

## Proposed API shape

- Introduce a source-neutral `ComicSearchRequest` containing query, opaque continuation token, and source-owned filter values.
- Introduce `ComicSearchPage` containing works, optional next token, and optional total count.
- Add a paged adapter method with a default first-page bridge to the existing `search(query)` method.
- Keep the current multi-source first-page API as a compatibility wrapper while the UI migrates to per-source continuation.
- Do not add global pagination that advances every source at once. Each source section owns its own “load more” state.

## Mihon adapter

- Use a stateless, one-based `PagedMangaRepository.getListPage(pageNumber, ...)` path for comic search.
- Preserve Mihon's native `MangasPage.hasNextPage`; do not infer the final page from a guessed page size.
- Encode the next page number in an adapter-owned, versioned opaque token (`mihon:v1:<page>`).
- Preserve relevance ordering, source metadata memos, and native `Manga` object mapping.
- Keep the existing mutable offset-based `getList()` behavior unchanged for the app's browse screens.

## Custom CSS adapter

- Keep first-page search available.
- Do not claim pagination until the CSS rule parser can prove a next-page URL or page parameter from a validated same-origin/explicit-CDN link.
- Reject arbitrary token URLs, cross-origin redirects, and unbounded page increments.
- Do not interpret novel Legado rules as manga pagination rules.

## Required regression tests

- First-page compatibility for legacy adapters.
- Independent next-page requests for two sources.
- Token rejected for a different source, query, or registry generation.
- Empty final page clears the next token.
- Duplicate results are deduplicated only inside the same source section.
- Per-source timeout and failure isolation on continuation.
- Cancellation propagation.
- Disabled source cannot continue a previously issued token.
- Invalid/oversized token and filter payload rejection.
- Native Mihon work identity remains resolvable after page two.
- CSS source without verified pagination never advertises `PAGINATION`.

## Acceptance gates

- Full JVM unit suite.
- Strict Preview lint.
- Android instrumentation compilation.
- Exact-commit Preview APK build and provenance hash.
- Manual acceptance with at least one installed Mihon manga extension.
- Manual acceptance with one user-configured CSS manga source; unsupported pagination must be clearly represented as unavailable, not simulated.
- Verify that novel search remains on the Legado path and that no comic query is sent to Legado.

## Explicit non-goals

- No cross-source result merging.
- No automatic source selection or background querying.
- No arbitrary JavaScript execution in CSS sources.
- No source pack bundled into the public APK.
- No production merge or release from this preview branch.


## RC42-F1 implementation status

Implemented on `feat/rc42f-comic-search-pagination`:

- Added `ComicAdapterSearchPage` as the adapter-owned page result.
- Added engine-owned `ComicSearchContinuation`, scoped to source ID, normalized query, adapter token, and a per-engine generation ID.
- Added `ComicSourceEngine.searchPage()` with per-source timeout, disabled-source handling, cancellation propagation, page-size/result validation, token-size validation, and capability enforcement.
- Added a backward-compatible `ComicSourceAdapter.searchPage()` default implementation. Existing adapters support first-page search without pretending to support pagination.
- Added regression tests for legacy compatibility, per-source continuation, source/query replay rejection, stale-engine token rejection, disabled-source continuation, and undeclared pagination.
- Added exact-commit CI for the JVM suite, strict lint, instrumentation compilation, Preview APK, and provenance hashes.

### Deliberate boundary

F1 provides the source-neutral API and enforcement layer. It does not yet make Mihon or CSS sources return a real next page. Mihon offset paging is F2; verified CSS next-page extraction is F3; per-source load-more UI is F4. No successful CI run or physical-device acceptance is claimed until the workflow reports success and a device test is completed.


## RC42-F2 implementation status

Implemented on the same Preview branch:

- Added `PagedMangaRepository` and `MangaRepositoryPage` as a stateless, one-based page contract.
- Implemented explicit page loading in `MihonMangaRepository`, calling the extension's real search/list page API and retaining its `hasNextPage` result.
- Kept the existing offset-counter `getList()` path intact for current browse screens.
- Delegated explicit page loading through `LazyMihonMangaRepository`, so an extension that finishes loading later still supports paging.
- Updated `MihonComicSourceAdapter` to advertise `PAGINATION` only when its repository implements the stateless page contract.
- Added a versioned `mihon:v1:<page>` continuation token with a bounded page number.
- Added adapter regression coverage for page 1/page 2, final-page termination, query/order forwarding, and native `Manga` identity retention.

### F2 boundary

The adapter and repository now have real Mihon page-number integration in code. This does not yet establish that an installed extension returns multiple pages successfully in a live environment. CI, live-extension verification, and Android device acceptance remain required. CSS manga pagination and UI load-more controls remain separate work.
