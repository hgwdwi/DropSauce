# RC52-C extension diagnostic accuracy

Source inspection: Keiyoushi index.pb support, known-index migration, extension installation/ownership, and developer extension tests exist. This is code evidence, not live catalog or installed-device evidence.

The developer test runner previously passed Search if the repository returned normally even with zero results. Require at least one nonblank title and URL. This is a sample search check, not proof all titles or all source variants work. A no-result sample is not verified, not necessarily a broken provider. Three JVM regression methods cover empty/invalid/usable result metadata.

MangaPageFetcher is used for developer page-image decoding and also the details preview path. Avoid generating fallback headers on cache hits and before extension-owned getImage calls; only generate them on direct network fallback. No change to authentication, trust checks, cache writes or native PageLoader. Actual fetcher integration and installed extensions still require Android verification.

Physical acceptance: install exact CI APK, refresh the configured extension index, record index result separately from installed and loaded extension counts, select a trusted installed comic source and public/authorized work, run developer diagnostics, inspect search/details/chapter pages/image individually, then manually open the same work in the native reader and verify page navigation. Treat blocked, failed and skipped separately; never infer reading success from index refresh. Do not share credentials, raw signed URLs or copyrighted page payloads in evidence.

CI pending. No real-source requests executed and no installed extension count measured in this stage.
