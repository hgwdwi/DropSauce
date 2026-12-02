# RC42-B — Mihon Comic Adapter and Shared Page Content

## Parent baseline

- RC42-A branch: `feat/rc42a-comic-engine-boundary`
- RC42-A commit: `d34e3995d7dde336984b3d4c44471afe221a2b8d`
- RC42-B branch: `feat/rc42b-mihon-comic-adapter`

## Scope

- Wrap already-loaded Mihon catalogue extensions in the generic comic source adapter contract.
- Explicitly exclude Mihon novel extensions from the comic adapter factory.
- Reuse the existing `MangaRepository.Factory` and `MihonMangaRepository` as the only extension transport and data-conversion owner.
- Add a source-neutral page-content contract for final image URL resolution, extension request headers, and source-owned image responses.
- Preserve extension `HttpSource.getImage()` overrides through the existing repository hook, including decrypt/unscramble implementations.

## Adapter behaviour

- Source identity is stable as `mihon:<catalogueSourceId>`.
- Display name and language are taken from the loaded Mihon source.
- Trust is `UNVERIFIED` until repository/package provenance can be independently established; installed does not mean trusted.
- Search uses the source repository's relevance listing.
- Work/chapter/page objects are cached for the lifetime of the adapter so the generic identity can be translated back to Kotatsu's richer model objects.
- Chapters and pages retain source order; chapter ordinals and page indices are explicit.
- A stale work/chapter/page identity fails closed instead of silently routing to another source.

## Page content contract

`ComicPageContentProvider` returns:
- resolved URL;
- optional source-specific request headers;
- optional source-owned OkHttp response.

When a response is supplied, the caller owns and must close it after consuming the body. When it is null, the shared downloader can use the returned URL and headers with its normal client. The generic loader does not bypass the Mihon repository's `getImage()` hook.

## Limitations

- The adapter factory is a source-integration seam; this change does not replace the existing Explore/catalogue UI or migrate the Compose reader to a new screen.
- The current custom CSS adapter still needs its own page-content provider before it can use the same loader.
- Search currently reads the first relevance page only. Pagination/filter controls are a follow-up.
- No installed third-party extension, live catalogue request, or device acceptance is claimed by unit tests.

## Verification

- `MihonComicSourceAdapterTest` covers source identity, search routing, chapter/page order, resolved image URL, extension headers, fallback response semantics, and novel-source exclusion.
- RC42-B CI runs the full JVM unit suite, strict Preview lint, instrumentation compilation, and Preview APK build.
