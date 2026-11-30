# RC10-E — safer maintenance and discovery feedback

Source maintenance (cache only, cache plus cookies, remove source plus cleanup) now requires explicit confirmation of the named source and displays consequences. The registry has a process-wide lock and an exact-configuration removal guard. Registry removal and cache/cookie cleanup are separate operations, not a single atomic transaction; a cleanup failure can leave residual cache or cookies after removal. Refresh reflects the remaining registry. No shelf, progress, bookmark or local-file deletion is performed. Stale confirmation fails closed for registry removal.

Generic localized errors replace raw exception messages in discovery/import paths to reduce disclosure of URLs or rule values. Users can dismiss the error, reload saved sources, or repeat explicit search. Previous results remain visible when the query or source selection changes and carry a notice; no automatic retry or network request. Polite live-region announcements cover loading, errors and shelf result/selection counts.

One added JVM regression test checks stale source deletion across store instances; seven new localized keys. Device checks: cancel/confirm maintenance, stale source, cleanup failure and registry reload, previous query/selection result notice, failure recovery, narrow layouts and TalkBack. No runtime/Gradle validation yet.
