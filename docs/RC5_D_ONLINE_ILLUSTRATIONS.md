# RC5-D online illustrations

Status: implementation and new tests committed; Android compilation, CI and device acceptance not yet confirmed.

## Implemented
- Inert ordered text/image blocks derived from RC4 sanitized HTML; lazy image attributes and relative same-origin URLs supported. Up to 40 image occurrences per chapter. No external images, arbitrary WebView, SVG, GIF or WebP.
- Chapter session retains block ordering and text-offset anchors. Image-only chapters accepted; consecutive images share an anchor and reopen at the first such block.
- Cache sanitized chapter HTML and validated image bytes in the existing 64 MiB / 512-file quota; legacy text caches remain readable in cached-only mode. A chapter may be available without all its images; missing images show a local retry placeholder, never trigger network in cached-only mode.
- Lazy Compose image rows, single-image failure isolation, explicit retry, click to open a full-window fitted preview (no pinch zoom or original-resolution gallery yet).
- Source-session downloads reuse RC4 same-origin redirect and raster validation: PNG/JPEG only, 4 MiB per asset, max side 8192, max 16 million pixels. Cached bytes are validated again before decoding. Display decoder downsamples to a longest side of approximately 1600 pixels. Per-reader bitmap LRU targets 12 MiB; visible Compose references and decoder working memory are additional.
- Chapter prefetch only prepares markup; image downloads are driven by composed rows while the dialog view is resumed. Loading is serialized per reader and repeated URLs share the memory/disk cache. No global automatic image downloads.
- If the existing replaceRegex policy disallows illustrated extraction, use text-only fallback and display a notice. Legacy cached text can also be shown as a fallback. Existing offline EPUB imports remain unchanged.

## Tests added
Five JVM tests for ordering, same-origin sanitation, image-only chapters, plain fallback and occurrence caps; two Android tests for cached PNG decode, image/markup cache discovery, clearing, cache miss, invalid raster, cross-origin rejection and size bounds. No execution evidence yet. Run the existing RC5 workflow and connected instrumentation.

## Manual acceptance
1. Read a controlled authorized illustrated chapter; verify text/image order, lazy-image URL resolution, repeated URL reuse and image-only chapter access.
2. Force one image to fail, verify text remains readable, retry after recovery.
3. Tap an image to see full-window fitted view; close and restore reading position.
4. Reopen cached book with airplane mode; loaded images remain visible, missing images remain placeholders with no network.
5. Verify foreign-origin image and redirect are blocked, PNG/JPEG size and bounds enforced.
6. Verify source/cache clearing, old plain cache migration, chapter prefetch without eager image downloads, and existing EPUB/CBZ navigation.
7. Verify memory consumption on device with several large consecutive images and rotation.

Known gaps: no image checksum integrity, expiration, exact image ordinal checkpoint, pinch zoom, original resolution or authenticated cross-origin CDN support. Full Android build and real-device tests remain release gates. No APK release or merge.

Next RC5-E: reading typography, theme, margins, display settings and more precise navigation/position restoration.
