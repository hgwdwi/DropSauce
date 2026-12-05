# RC64 — Webtoon adjacent-chapter append idempotency

## Defect

The reader's adjacent-chapter loader previously trimmed an old chapter before calling
`ChapterPages.addFirst/addLast`. Those collection methods reject a chapter ID that is already
present, but the trim had already happened. A repeated or concurrent boundary callback could
therefore evict a still-visible chapter even though the duplicate chapter was not appended.

## Change

- Move duplicate detection and trimming into atomic, synchronized bounded append/prepend methods.
- Reject an already-present chapter before any trimming occurs.
- Return the actual append/prepend result from `ChaptersLoader.loadPrevNextChapter`.
- Preserve the existing 120-page trim threshold and direction-specific eviction behavior.

## Regression coverage

- Duplicate next-chapter append does not evict the first chapter.
- Duplicate previous-chapter prepend does not evict the last chapter.
- A genuinely new adjacent chapter still triggers the existing trim policy.
- The full JVM unit suite, strict Android Preview lint, instrumentation compilation, Android 15
  emulator tests, and Preview APK build run in the RC48 verification workflow.

## Acceptance boundary

These are deterministic collection/loader regression checks. They do not replace physical-device
verification of Webtoon scrolling, source image loading, or real network behavior.
