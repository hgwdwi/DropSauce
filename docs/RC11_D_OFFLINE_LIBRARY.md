# RC11-D offline library

A separate offline library is accessible from the online shelf and source manager. A single cache-root scan groups current registered enabled compatible sources; root usage includes orphaned and older configuration files without double-counting. Search matches title or source name; default filters for chapter availability, with a directory-only toggle and incremental display.

Opening a book revalidates its source configuration, directory and chapter file availability, and uses the existing cached-only reader. No network fallback. Chapter counts reflect metadata only, not decoded text or complete illustrations.

Book cleanup requires confirmation and revalidates current source configuration; only recognized files under the exact source/configuration/book hash are deleted. It never deletes local imports, shelf entries, progress, bookmarks, cookies, or other books. File deletion is not transactional; failure may leave partial cache. Refresh follows cleanup. Existing global budgets remain.

Two instrumentation test declarations cover aggregated usage and isolation. Seven localized resources. Device checks: empty/library refresh, search/filter, directory-only row, offline open, source change, eviction, cleanup cancellation/failure and reader return. Build and runtime verification pending.
