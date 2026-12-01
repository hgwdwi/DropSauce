# RC41-E5 dedicated chapter reader

Enabled registered manga sources can open a full-available-window Compose reader after explicit chapter-scoped consent. The confirmation states the extracted page count and configured source/CDN origins; subsequent page navigation loads only the already extracted image URLs. No automatic traversal to other chapters. The previous per-request confirmation flow remains available in the source manager.

Reader supports previous/next navigation, image fitting, retry and closing. Existing JPEG/PNG signature and decoder validation remains in place; the reader requests a downsampled bitmap with maximum 2048-pixel side and 16 MiB per bitmap instead of the 1024-pixel draft preview. Session LRU retains at most three images and 24 MiB of bitmap allocations, with no disk persistence. Displayed and in-flight decoding allocations may temporarily exceed the cache budget. Eviction releases references without recycling a displayed bitmap. Optional next-page prefetch is off by default and canceled on navigation or close; failed prefetch does not alter the visible image or progress.

For saved books, optional automatic checkpointing is off by default. Only a successfully loaded selected image may update progress, never a prefetched image. Existing exact chapter/page URL registry checks apply; navigation is disabled during a checkpoint write. A failed write is reported. Entry enablement is checked before network/cache access and again after decoding. No claims of native global-reader integration, disk cache, continuous vertical scroll, pinch zoom, immersive system-bar hiding, WebP, or full-device runtime validation.

Five offline cache test methods added. CI and device validation pending. No live manga requests were performed during development.
