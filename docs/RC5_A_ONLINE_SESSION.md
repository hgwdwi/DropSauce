# RC5-A online novel reading foundation

Base: RC4-E candidate 6ee18d7. RC4 verification is pending; do not merge this branch before the RC4 gates pass.

## Implemented
- One book / one isolated LegadoHttpReader session, explicit chapter loading and previous/next navigation, stable URL-based restoration.
- Bounded in-memory LRU (default 5 chapters and 4 million UTF-16 code units); no disk chapter cache or automatic network traffic.
- Failed/cancelled chapter loads retain the prior page. Prefetch is explicit and never commits position. Scroll events for another chapter are rejected.
- App-private SharedPreferences progress, keyed by SHA-256 of source and book URL, maximum 100 books, URL plus UTF-16 character offset, synchronous commit on IO. No cookie, header or chapter content stored. Chapter URL can include source-specific query data: never log it or export without review.
- Eight JVM tests and two Android persistence instrumentation tests; not yet executed.

## RC5-B UI integration
Introduce a dedicated reading surface rather than expanding the existing 16,000-character preview. Connect the session to the selected book and full directory, provide prev/next, chapter jump, loading/error/retry, lifecycle cancellation, configurable text layout and scroll restoration. Save position after successful load and debounced scroll checkpoints; serialize writes, suppress stale callbacks, handle failed saves non-destructively. Use a confirmed fallback if a previously saved chapter is gone. A character offset must be mapped to the actual displayed text; do not use raw pixel offset as its substitute.

## RC5-C/D
Opt-in bounded prefetch and disk content cache, followed by inert text/image blocks and same-origin validated illustration loading; no arbitrary WebView networking or cross-origin image requests. Add localization, device acceptance and regression evidence before producing a candidate APK.
