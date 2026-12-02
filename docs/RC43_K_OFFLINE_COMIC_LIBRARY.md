# RC43-K — Offline-first comic library

## Parent and branch
- Parent PR: RC43-J, `feat/rc43j-comic-offline-chapters`
- Parent commit: `d8f9a0faa6bda5b234593708877c086683d10b8a`
- Candidate branch: `feat/rc43k-offline-comic-library`

## Objective
A fully downloaded comic chapter must be discoverable and readable after process death, app restart, source disablement, and loss of network connectivity. Opening the offline copy must not rebuild a source adapter or fetch the source directory/page list.

## Durable catalog design
- Upgrade the per-chapter manifest to version 2 while retaining a reader for version 1 manifests.
- Register the exact page count and page URL fingerprints when a download is requested; an existing cached chapter is also indexed when its pages are found on open.
- Merely browsing a chapter without cached pages does not allocate an offline directory or evict saved chapters.
- Persist only non-secret display metadata (work title, chapter title, ordinal) and opaque identifiers.
- The source configuration scope, work URL and page URLs are represented by SHA-256 fingerprints; raw source rules, headers, cookies, signed chapter URLs and signed image URLs are not written to the manifest.
- Offline catalog IDs are opaque SHA-256-derived directory names.
- The library reconstructs page placeholders from the manifest's page count and index. The actual URL is not required for local playback.
- A page is counted as downloaded only when its manifest entry and file length agree. SHA-256 and JPEG/PNG signature are verified when the page is read.
- The last-read page index is atomically checkpointed, so it survives force-stop and reboot.

## Offline-first reader path
1. The library enumerates the local chapter manifests only.
2. A complete chapter opens from its opaque catalog ID.
3. The reader calls `readOfflinePage(chapterId, pageIndex)`.
4. No `ComicSourceEngine`, registered source, source rule, page URL, HTTP request, disposable cache, or source directory lookup is required.
5. Missing/corrupt offline data fails visibly; offline-only mode never silently falls back to the network.
6. Previous/next chapter navigation is limited to complete chapters for the same work.

## User interface
- Global Offline Comic Library entry in the comic/source dialog.
- Lists complete and partial chapters with page counts and storage usage.
- Complete chapters can be opened offline; partial chapters are shown but cannot be opened as complete copies.
- Delete operates on one opaque chapter ID only.
- Offline reader persists last-page progress and retains the existing swipe, RTL/LTR, bounded bitmap and long-strip tile rendering behavior.
- English, Simplified Chinese, Traditional Chinese and Japanese strings are included.

## Compatibility and privacy
- Version 1 page-cache manifests remain readable for the existing online path.
- When a previously cached chapter is next opened online, matching page entries can be upgraded with URL fingerprints without redownloading their bytes.
- Old chapters whose directory/page list has never been reopened after upgrade cannot be discovered offline if their page URL list was never persisted.
- The offline catalog is app-private. Uninstalling the app removes it; export/backup of offline comic payloads is out of scope for RC43-K.

## Verification
- JVM tests cover manifest recreation, source-config independence, offline catalog listing, URL/config redaction, last-page checkpoint, opaque-ID deletion, storage bounds and corruption detection.
- Android instrumentation test recreates the store (cold-process analogue), opens a chapter by ID, reads a page without source configuration and decodes the bitmap.
- CI runs the complete JVM suite, strict Preview lint, instrumentation compilation, the offline catalog instrumentation test on an API 35 emulator, and builds an exact-commit Preview APK with SHA-256 provenance.

## Release gate
Do not merge until RC43-J is accepted, the K workflow passes, the APK provenance verifies, and a target-device airplane-mode test confirms cold-start library entry, chapter opening, page navigation, resume and delete.
