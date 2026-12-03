# RC48 — Offline comic library backup and restore

## Parent
- Parent PR: [RC47 offline comic chapter CBZ export](https://github.com/hgwdwi/DropSauce/pull/71)
- Parent branch: `feat/rc47-offline-chapter-cbz-export`
- Parent candidate SHA: `aa7c4258787ac9aa51bfd352ccbeaff940650dac`
- Candidate branch: `feat/rc48-offline-comic-backup-restore`

## Goals
- Export the entire offline comic library or a selected work/chapter set to one portable ZIP backup.
- Restore a backup on a different device without source rules, source credentials, network access or the original source installation.
- Preserve the opaque chapter ID and catalog metadata so existing offline reader/resume flows continue to work.
- Support safe merge restore with explicit duplicate handling; never silently overwrite existing chapters.
- Report imported, skipped, rejected and restored byte counts.

## Archive format
- ZIP container with a versioned root `backup.json`.
- Store each chapter beneath `chapters/<opaque-chapter-id>/manifest.json`.
- Store image payloads beneath the same chapter directory using only the manifest-validated page filename.
- Keep page order, MIME, length and SHA-256 from the existing offline manifest.
- Include no raw page URLs, chapter URLs, source rules, headers, cookies, source-scope values or authentication data.
- Preserve titles, chapter ordinal and last-read page metadata.
- Reject unknown format versions rather than attempting unsafe best-effort import.

## Safety and integrity
- Validate the complete archive structure before making any chapter visible in the library.
- Reject path traversal, absolute paths, duplicate ZIP entry names, unexpected files, malformed IDs, invalid page names, unsupported MIME types, oversized manifests, excessive chapters/pages, and ZIP bombs.
- Stream page payloads to a private staging directory while enforcing per-page and total byte limits and computing SHA-256.
- Verify every staged page against its manifest and image signature before commit.
- Commit each chapter directory atomically; never expose a partially restored chapter.
- Use a journaled restore transaction so interrupted multi-chapter restore can be recovered or rolled back on next store initialization.
- Default duplicate policy is SKIP. REPLACE is explicit and uses an atomic staged swap with rollback.
- Keep existing storage quotas and chapter count limits; fail closed when the selected restore cannot fit.
- Keep the current on-disk chapter manifest schema unchanged.

## User experience
- Add backup-all action to the offline comic library.
- Add backup-selected-work action, including all its chapters.
- Add restore action using Android Storage Access Framework.
- Show preflight summary before restore: archive version, chapter count, page count, byte size, duplicate count and available storage.
- Default to merging new chapters and skipping duplicates. Offer replace-existing only as a deliberate choice.
- Show progress and a final report; cancellation must leave no partially visible chapters.
- Localize English, Simplified Chinese and Japanese strings.

## Regression gates
- Round-trip a complete multi-chapter library and verify page hashes, metadata and resume positions.
- Restore on a fresh store with no source configuration and open pages using opaque chapter IDs.
- Test duplicate skip and explicit replace, insufficient storage, malformed manifests, traversal, duplicate entries, truncation, corrupt images, zip bombs and interrupted restore recovery.
- Verify export is deterministic in logical content and excludes all source secrets/URLs.
- Full JVM suite, strict Preview lint, Android 15 instrumentation, exact-commit Preview APK and SHA-256 provenance.
- Physical iQOO Neo9 validation for SAF backup/restore and a cross-install restore.

## Release gate
- Keep this PR as a draft child of RC47.
- Do not merge before RC47 and its parent chain are accepted.
- Do not claim cross-device acceptance until a backup made on one installation is restored and opened on another clean installation.
