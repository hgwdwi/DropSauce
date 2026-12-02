# RC42-E — In-app Comic Details and Reader Flow

## Parent baseline

- RC42-D branch: `feat/rc42d-comic-source-browser`
- RC42-D commit: `ad335ab9712e6b502b73d174424414ad633ac4f1`
- RC42-E branch: `feat/rc42e-comic-reader-flow`

## Implemented

- Search results now open source-aware work details rather than leaving the app.
- Chapter requests reuse the same process-local `ComicSourceSession` and adapter instances used by search.
- Chapter selection resolves ordered pages through `ComicSourceEngine.pages()`.
- Page rendering uses the source-owned `ComicPageContentLoader` response when available; sources without that capability fall back to a bounded no-redirect HTTP request using the supplied headers.
- Page bodies are streamed with a 12 MiB hard cap and image MIME validation.
- Raster bounds are checked before handing bytes to the image decoder: maximum dimension 30,000 px and maximum 40 million pixels.
- At most two page network loads run concurrently; the reader retains at most three page byte arrays in its in-memory cache.
- A failed page can be retried without restarting the chapter.
- Back navigation returns Reader → Details → Search without rebuilding the source engine.

## Resource and safety limits

- Four selected search sources maximum.
- Source adapters keep their own URL, authentication, redirect, CDN, and image transformation rules.
- CSS sources retain their stricter source-owned image validation and 4 MiB limit.
- Reader fallback transport disables redirects and connection retries.
- Per-page read cap: 12 MiB; in-memory page cache: 3 pages.
- No persisted library IDs, downloads, or reading progress are rewritten by this increment.

## Limitations

- This is an adapter-backed reader surface, not yet a replacement for Kotatsu's full native reader feature set.
- Page progress is not persisted between process restarts.
- No device-level acceptance is claimed until the Preview APK is installed and tested with real Mihon and custom CSS sources.

## Verification

- RC42-E CI runs the complete JVM unit suite, strict Preview lint, instrumentation compilation, and universal Preview APK build.
