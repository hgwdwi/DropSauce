# RC42-E — Unified Comic Discovery

## Parent

- RC42-D branch: `feat/rc42d-parallel-comic-search`
- RC42-E branch: `feat/rc42e-unified-comic-discovery`

## User-visible integration

- The Explore manga search route now opens the integrated comic discovery screen.
- The discovery screen loads a single `ComicSourceEngine` from `ComicSourceRegistry`.
- The source catalogue combines installed Mihon manga extensions with registered custom CSS manga sources.
- Mihon sources are drawn from the app's active/visible source repository, respecting the selected language, hidden packages, and content-warning filter. Novel and LN Reader sources are excluded.
- Users explicitly select up to four enabled sources before searching. The existing confirmation step remains before requests start.
- Search sections preserve the selected-source order and report per-source failures/timeouts independently.
- Selecting a Mihon result resolves its original native `Manga` object and opens the existing details/reader pipeline.
- Selecting a custom CSS result opens the existing source-specific detail, chapter, consent, and image reader flow.
- The custom manga shelf remains available; disabled custom sources remain visible but cannot be opened.

## Safety and lifecycle

- Incognito mode blocks the integrated discovery surface. When content filtering is active, installed Mihon sources remain available under the app's filter while unclassified custom CSS sources are disabled.
- Custom CSS operations continue to recheck the source registry's enabled state and policy.
- Mihon calls continue through Kotatsu's existing `MangaRepository`, including extension image headers and stream handling.
- Search stays bounded to four sources and 30 seconds per source.

## Tests

- Added regression assertion that a Mihon search hit can be resolved back to its exact native `Manga` entity.
- Existing engine, CSS transport, Mihon chapter/page, timeout, cancellation, and source-isolation tests remain in the full JVM suite.

## Scope boundary

- This stage integrates discovery and navigation. Mihon chapters/pages continue through the established native details/reader implementation rather than duplicating the app's reader.
- Custom CSS chapters/pages continue through the existing consent-first Manga Workshop reader.
- Live third-party source availability and physical-device reading still require device acceptance; CI does not claim those external integrations are live-tested.
