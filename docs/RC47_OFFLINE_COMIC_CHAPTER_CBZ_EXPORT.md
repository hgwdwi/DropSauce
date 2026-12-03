# RC47 — Offline comic chapter CBZ export

## Parent
- Parent PR: [RC46 comic offline storage center](https://github.com/hgwdwi/DropSauce/pull/70)
- Parent branch: `feat/rc46-comic-offline-storage-center`
- Parent candidate SHA: `6629944db29c2f09e42dd4de9f3c01b235354935`
- Candidate branch: `feat/rc47-offline-chapter-cbz-export`

## User-visible behavior
- Add an **Export CBZ** action to each chapter in the offline comic library.
- Enable the action only for chapters currently catalogued as complete.
- Use Android's Storage Access Framework to let the user choose the destination and filename.
- Export page images in reading order with zero-padded numeric filenames and a `ComicInfo.xml` metadata entry.
- Support JPEG and PNG payloads.
- Localize the action and success message in English, Simplified Chinese and Japanese.

## Integrity and privacy
- Export reads only the dedicated offline store by opaque chapter ID. It does not instantiate a source engine, contact a network, or require the original source configuration.
- The store guard remains held for the complete export, preventing concurrent deletion or audit from changing the chapter between validation and writing.
- A full preflight validates every page before the output factory is invoked, so invalid or incomplete chapters never open or truncate the selected destination stream. The writing pass checks each page's size and SHA-256 again.
- The exporter owns and closes the stream created by the output factory; the Android SAF callback does not open the destination until preflight succeeds.
- Reject incomplete chapters, missing/corrupt pages, unsupported MIME types, invalid image signatures, more than 10,000 pages, or more than 1 GiB of uncompressed image data.
- Archive paths are generated from page indexes only. Raw source URLs, source rules, headers, cookies, CDN URLs, source-scope hashes and internal chapter IDs are not included in the archive.
- Export does not modify or delete the offline chapter. No on-disk schema migration is introduced.

## Regression coverage
- Verify ZIP entry order, JPEG/PNG payload integrity, ComicInfo metadata and XML escaping.
- Verify incomplete chapters fail before any archive bytes are written.
- Verify corrupt stored pages cannot be exported.
- The existing full JVM suite, strict Preview lint, Android 15 offline-store/comic pipeline instrumentation, exact-commit Preview APK and SHA-256 provenance remain release gates.

## Release gate
- Keep this PR as a draft child of RC46.
- Do not merge before RC46 and its parent chain are accepted.
- Physical iQOO Neo9 validation must confirm SAF destination selection, CBZ opening in an external comic reader, large-chapter responsiveness, and that export leaves the original offline chapter readable.
