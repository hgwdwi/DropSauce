# RC43-E — Long comic strip region decoding and memory control

## Parent and branch
- Parent RC43-D branch: `feat/rc43d-comic-request-dedup`
- Parent commit: `b405c7e5442eeffd14a063373b605453a0e6385d`
- RC43-E branch: `feat/rc43e-comic-strip-tiles`

## Scope
Support unusually tall JPEG/PNG comic pages without decoding the entire page into one large bitmap. Keep ordinary pages on the existing sampled single-bitmap path.

## Asset safety limits
- Encoded page body: at most 16 MiB.
- Width: at most 8,192 pixels.
- Height: at most 65,536 pixels.
- Total source pixels: at most 128,000,000.
- Only JPEG and PNG are accepted for this path.
- The existing novel illustration asset limits remain unchanged.

## Tiled rendering
- A page is treated as a long strip when height is greater than 8,192 pixels and at least three times its width.
- Region coordinates refer to the original encoded image.
- A power-of-two sample size keeps decoded tile width at or below 2,048 pixels.
- Each tile covers at most 1,024 decoded rows; maximum decoded tile area is 2,097,152 pixels.
- The Compose LazyColumn decodes visible tiles on demand; it does not allocate a full-height bitmap.
- Tile decode concurrency is one. Each tile bitmap is recycled when its lazy item leaves composition; cancelled decode results are recycled before publication.

## Memory policy
- Page-preview memory cache is reduced to 16 MiB and two entries.
- Cache weight is decoded allocation size for ordinary pages and encoded byte size for tiled pages.
- Android memory-pressure callbacks trim the LRU to 8 MiB at moderate pressure and clear cached references at low/critical pressure.
- The currently displayed page remains held by UI state even if its LRU entry is trimmed. Cached ordinary bitmaps are not explicitly recycled while a UI reference may still exist.

## Tests
- Pure JVM tests cover tile coverage, adjacency, power-of-two sampling, normal-page detection and dimension rejection.
- Android instrumentation test uses the real BitmapRegionDecoder to compare the first, middle and final decoded tile pixels with the original tall PNG.
- Existing request deduplication and prefetch behavior remains inherited from RC43-D/RC43-C.

## Verification and release gate
- Exact-commit CI runs the full JVM unit suite, strict Preview lint, instrumentation compilation and Preview APK build with SHA-256 provenance.
- Physical-device testing is still required for rapid page switching, memory-pressure callbacks, very tall images and repeated opening/closing.
- Draft only; do not merge or release until CI and device checks pass.
