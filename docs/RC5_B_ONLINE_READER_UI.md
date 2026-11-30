# RC5-B independent online reader

Status: source implementation committed; Android build and device acceptance pending.

## Entry and behavior
From a saved supported Legado source, search, select a book and choose Read online / Resume. The separate full-window dialog revalidates the saved source and refetches the directory using the original search-result seed variables (bounded arguments). It does not import an EPUB. Existing chapter preview and offline import remain unchanged.

The reader lazily displays full text as bounded lossless UTF-16 chunks. It offers previous/next, all-directory chapter selection, loading, retry and save-error indicators. On failure keep the previous page. Missing saved chapters require explicit directory selection. Source URLs and rule values are not included in UI errors.

Progress is stored after successful display and 500 ms settled first-visible-chunk changes, with serialized saves and explicit close flush. Saved instance state carries the latest anchor on recreation. System back/background flush is best effort; process death before a checkpoint can lose recent scroll position. Anchors are chunk starts (at most 256 UTF-16 code units per chunk), not exact glyph or pixel positions. Long paragraphs may wrap at chunk boundaries. The session remains memory-only and reopening still needs network directory access.

## Verification
- Four new JVM JUnit tests for lossless reconstruction, surrogate boundaries, offsets and minimum size.
- Independent local Kotlin compile and smoke test of exact chunker blob `321839a265d9817eb02dbe21fe16d38b505e61df`: PASS for Unicode, bounds and offsets; 2,000,000-character unbroken text split into 7,813 chunks and reconstructed losslessly. This is not Android/Gradle CI evidence.
- Android UI/CI: pending.

## Device acceptance
1. Open a supported book and read text beyond the old 16,000-character preview cap.
2. Scroll, switch directory and back, verify position remains near the same chunk.
3. Jump beyond chapter 200 using the full directory and navigate previous/next.
4. Fail a chapter request and retry without losing the prior page.
5. Close, reopen via Read online / Resume, rotate and restore near the saved anchor.
6. Delete/reorder a saved chapter in a controlled source; require explicit selection if missing.
7. Test Chinese, English, Japanese, dark theme, gesture navigation, and existing offline EPUB/CBZ functionality.
8. Check that dismissal cancels UI-lifecycle network work and does not create a local EPUB.

No background automatic prefetch, disk body caching, online images, new book history UI, public release or merge in this phase.
