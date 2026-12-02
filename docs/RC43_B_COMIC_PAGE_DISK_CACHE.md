# RC43-B — Source-aware comic page disk cache

## Parent

- RC42-J branch: `feat/rc42j-comic-operation-guards`
- Parent commit: `c49ba15090465793a2136be02a95836b63d6c9ee`
- RC43 branch: `feat/rc43-comic-page-disk-cache`

## Scope

Connect the independent CSS comic reader to the existing bounded `@PageCache` storage without replacing the source-owned image transport.

## Implementation

- Reuse `LocalStorageCache` and its existing `PageCache` LRU storage budget (512 MiB default, constrained by available storage).
- Namespace keys with `comicv1-` and SHA-256 hash the source ID, source configuration scope, chapter URL, page URL, and page index.
- Never put raw URLs, source rules, Referer values, or other source configuration in the disk-cache key.
- Cache only validated JPEG/PNG encoded bytes, after the response has passed the existing MIME, 4 MiB, raster-signature, and dimension checks and the bitmap has decoded successfully.
- Decode cached bytes through the same bounded downsampling path as network bytes.
- Keep the existing 24 MiB / 3-entry in-memory bitmap LRU.
- Existing opt-in next-page prefetch now also warms the disk cache.
- Corrupt, oversized, unsupported, or unreadable cache entries are treated as misses; a later successful fetch replaces the same key.
- Disk-cache write failure does not prevent a successfully decoded page from being displayed.

## Explicit non-goals

- No change to Legado novel parsing or TTS.
- No automatic redirects or retries are added.
- No cache TTL is claimed; eviction remains governed by the existing disk LRU.
- Adaptive multi-page prefetch and request single-flight are follow-up increments.
- No merge, release, or physical-device acceptance is claimed by this change.

## Verification

The RC43 workflow runs the full JVM unit suite, strict Preview lint, instrumentation compilation, and Preview APK assembly on the exact candidate SHA.
