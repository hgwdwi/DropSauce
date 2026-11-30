# RC5-C offline cache and prefetch

Status: source and five Android instrumentation tests committed; build and runtime validation pending.

## Behavior
- Existing session's bounded memory LRU remains the first tier.
- Cache-first plain-text reads; cache misses use the existing same-origin reader only in online mode.
- Online initialization refreshes the directory; an IOException may fall back to a cached directory and a cached-only session.
- The saved source screen exposes up to 100 cached book summaries. Opening one is explicitly cached-only and does not fetch any directory or chapter. Return via normal online search to reconnect and refresh.
- Cached-only navigation disables chapters whose local files are absent. If the saved chapter is not available, select an available chapter in the directory.
- Next-chapter prefetch defaults off, setting persists. In resumed reader, schedule one request after 750 ms, cancel on pause/navigation/disable. Session mutex deduplicates loads within the session; no global background downloader or job scheduler.
- Cache writes are best effort: disk failure must not prevent a successful network chapter from being read.

## Limits and privacy
- App cacheDir/legado-online-v1, disposable and OS-evictable; not a permanent offline download.
- Default committed-file budget 64 MiB and 512 entries across sources; maximum chapter 2 million UTF-16 code units / 8 MiB UTF-8; directory 2 MiB and 10,000 chapters.
- Global process lock, atomic replacement and oldest-access eviction; preserve own directory where possible. Temporary staging can transiently exceed committed-file budget.
- Source URL hash and source configuration hash isolate cache; removing a source or clearing its cookies also clears that source's cache. Source-specific cache clear preserves other sources and reading progress.
- Cache includes chapter/book URLs, title and body, never serializes rule variables, cookies or headers. URLs may contain sensitive query values; do not log or export.
- Invalid UTF-8 and malformed directory JSON rejected; valid UTF-8 corruption is not cryptographically detected. Online body cache may become stale: clear source cache to refresh. Cache filenames are hashed, contents are not encrypted.
- Offline directory deliberately omits rule variables; cached-only mode never uses its reconstructed chapter records for network requests.

## Validation
Five instrumentation tests cover roundtrip, source/config isolation, entry and byte eviction, invalid UTF-8/JSON and clearing. Run on Android with the existing RC5 verification workflow and connected tests. No Android execution evidence yet.

Manual gates: enable prefetch, verify one next chapter fetch and cancellation; close/reopen cached novel with airplane mode, verify no requests; verify uncached chapter is disabled; clear one source and ensure other source cache remains; change source rules and check old cache inaccessible; check errors and existing offline import/reader flow. No APK release or merge.

Next: RC5-D typed text/image blocks, same-origin validated illustration requests and bounded image cache; avoid allowing WebView or image loader to bypass source session.
