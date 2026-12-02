# RC43-J — Comic offline chapter downloads

## Parent
- RC43-I branch: `feat/rc43i-comic-chapter-navigation`
- RC43-I head at branch point: `35706b541d284df4685a3a27100053043ab11e76`
- RC43-J branch: `feat/rc43j-comic-offline-chapters`

## Scope
Add durable, source-neutral offline storage for complete comic chapters. This is separate from the existing bounded disposable page cache.

## Behavior
- Download the current chapter's complete page list from the selected source adapter.
- Each page is fetched through the source-neutral `ComicPageContentLoader`; source-owned response policy remains inside the adapter.
- A page is committed only after its response has passed the existing JPEG/PNG signature, MIME and raster-bound validation.
- Offline page files are content-addressed and source/configuration scoped. Raw source rules, headers, cookies and CDN configuration are not written into the offline manifest.
- A versioned manifest records the expected page count, page identity key, MIME type, byte count and SHA-256 digest.
- Page data and manifest updates use staged writes and atomic rename. A page is visible as downloaded only after the manifest commit.
- Opening a page checks durable offline storage before the disposable LRU cache or network.
- Missing/corrupt pages fall back to the normal cache/network path; corrupted files are not trusted.
- Cancelling or interrupting a download leaves verified pages in place. Resume skips pages that still pass integrity verification.
- The reader exposes download/resume, stop and delete-offline-copy controls, with Chinese Simplified/Traditional, Japanese and English labels.
- Storage is bounded to 1 GiB total, 512 MiB per chapter and 100 chapter directories. Least-recently-used other chapters are evicted when needed; the active chapter is protected during its write.
- A chapter is reported offline-ready only when every current page URL is present and verified.

## Automated coverage
- Persistence after store recreation.
- Exact page-list and source-configuration isolation.
- SHA-256 corruption detection and invalid-entry removal.
- MIME signature rejection.
- Chapter-scoped deletion.
- Resume skips previously verified pages.
- Cancellation retains committed pages and a subsequent run fetches only missing pages.
- Full JVM unit suite, strict Preview lint, Android instrumentation compilation and exact-commit Preview APK.

## Evidence limits
The store and resume coordinator are covered by JVM tests. The Android bitmap pipeline has an instrumentation test that reads and decodes a stored page without invoking the source loader; CI compiles instrumentation tests but does not yet run this test on a device.

This phase persists verified page bytes, but the source chapter directory and page URL list are still obtained from the live source before the reader opens. Therefore cold-start, airplane-mode entry into a chapter is not yet supported. RC43-K will add an offline chapter index and offline-first chapter opening.

## Release gate
Do not merge or release until RC43-F through RC43-I are accepted, all RC43-J CI steps pass, and offline open/resume/delete behavior is verified on the target Android device.
