# RC42-G — Custom CSS Comic Search Pagination

## Parent

- RC42-F branch: `feat/rc42f-comic-search-pagination`
- RC42-G branch: `feat/rc42g-css-comic-pagination`

## Pagination contract

The custom CSS comic adapter supports bounded result paging without interpreting arbitrary links from search HTML.

1. Search HTML rows are parsed with the existing restricted CSS selector grammar.
2. A response is split into batches of 20 works. The adapter continuation token is versioned as `css:v1:<pageNumber>:<rowOffset>`.
3. When the configured `searchUrl` contains one explicit `{{page}}` placeholder, the adapter advances the numeric page number after exhausting the current HTML page.
4. Without `{{page}}`, the adapter only slices rows returned by the current HTML page. It never guesses a next URL or increments a page number.
5. `{{page}}` is replaced only with an integer in the range 1..1000. Arbitrary token URLs, scripts, regex, and next-link extraction are not supported.
6. Search page URLs continue through the existing same-origin URL validator. The workshop HTTP client keeps redirects disabled.
7. Empty search HTML is a valid terminal page. Chapter and image pages remain non-empty and keep their existing validation.
8. Source-enabled and active-policy callbacks are checked before and after every network operation.

## Implementation

- Added `MangaWorkshopSource.supportsSearchPagination()`.
- Extended `searchUrl()` with the bounded numeric page placeholder.
- Extended `MangaWorkshopOnline.search()` to request an explicit page number.
- Added `MangaWorkshopCssAdapter.searchPage()` with 20-result batches, in-page offsets, and numeric next-page tokens.
- Declared `PAGINATION` capability for the CSS adapter because it can return continuation tokens for oversized HTML result pages and configured page placeholders.
- Updated the generic engine to stop if a continuation page contains only works already returned by the same source, preventing endless loops when a site ignores its page parameter.

## Regression tests

- Numeric page placeholder expansion and bounds.
- Multiple page placeholders rejected.
- Empty search page accepted as a terminal page.
- 25-result HTML page split into 20 + 5.
- Explicit page placeholder advances only after the current HTML page is exhausted.
- No-placeholder source never advances the network page number.
- Repeated-only source page terminates generic pagination.

## Acceptance boundary

This increment implements CSS pagination rules and adapter behavior. It does not add UI controls for per-source “Load more”, and it does not claim live third-party CSS source availability or device acceptance. Those remain separate integration gates.
