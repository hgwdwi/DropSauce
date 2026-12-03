# RC43-L — Offline comic library management

## Parent and branch
- Parent PR: [RC43-K](https://github.com/hgwdwi/DropSauce/pull/52)
- Parent branch: `feat/rc43k-offline-comic-library`
- Parent commit: `1a5eb73d14d7ec3cd152bbe2ca9e44f0a63c360e`
- Candidate branch: `feat/rc43l-offline-library-management`

## Objective
Make a growing offline comic library maintainable without opening online sources. Users can group chapters by work, filter complete and partial downloads, select visible chapters, delete multiple offline copies, and run a local integrity audit.

## Library management
- Group catalog rows by source ID, source-configuration hash, and opaque work key; display the work title once per isolated source scope.
- Filter all, complete, or partial offline chapters.
- Select individual chapters or all currently visible results.
- Delete multiple chapters using validated opaque catalog IDs only.
- Preserve the existing single-chapter delete and offline reading paths.
- Keep the offline library usable without source adapters, source rules, headers, cookies, or network access.

## Integrity audit
- Verify each committed page's expected length, SHA-256 digest, JPEG/PNG signature, and catalog URL fingerprint when present; actual bitmap decoding remains the reader's responsibility.
- Remove corrupt or missing page entries from the manifest; unreferenced page files and abandoned stage files are cleaned.
- Keep unreadable manifests untouched and report them rather than deleting potentially recoverable user data.
- Continue reading legacy v1 page manifests; legacy pages without catalog URL fingerprints are still checked by size, digest, and MIME signature.
- Report scanned chapters, verified pages, removed invalid pages, removed orphan files, unreadable manifests, and resulting storage usage.

## Tests
- Tampered payload is removed and the chapter becomes partial.
- Orphan staging file is removed while valid page bytes remain readable.
- Batch deletion removes only valid opaque chapter IDs, deduplicates IDs, and leaves invalid paths untouched.
- Existing catalog persistence, source-scope isolation, URL/config redaction, offline read, checkpoint, and bounded storage tests remain in the full suite.

## Verification
- Full `:app:testGithubDebugUnitTest` suite.
- Strict `:app:lintGithubPreview`.
- Instrumentation compilation and API 35 emulator run of the comic image pipeline tests.
- Exact-commit Preview APK with SHA-256 provenance.

## Release gate
Keep this PR Draft until RC43-K is accepted and all L checks pass. Target-device testing remains required for offline library filtering, multi-delete, corruption repair, airplane-mode entry, chapter navigation, and resume.
