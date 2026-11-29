# Comic and Novel Library — Implementation Plan

Status: implementation planning, not yet device-verified.

## Goal

Make the local library usable as two clear reading shelves without replacing the existing Kotatsu-derived storage, indexing, import, or reader pipelines:

- **Comics**: CBZ/ZIP image archives, image folders, and PDF page collections.
- **Novels**: imported EPUB/TXT-converted EPUB and supported downloaded web-novel EPUBs.

The existing local library remains the single source of truth. This feature must not duplicate files, create a second index, or fork reader progress.

## Repository facts verified before implementation

- `ImportDialogFragment` already imports archives, PDFs, EPUB and TXT, plus image folders and TXT folders.
- `LocalMangaParser` already parses image archives/folders, PDF and EPUB.
- `EpubParser` extracts EPUB metadata, spine and TOC.
- `LocalMangaRepository` currently returns one undifferentiated local list.
- Downloaded novels and manga can both carry `index.json`; index presence alone is therefore not a reliable content-type classifier.
- Imported EPUBs have no Kotatsu index and are parsed through the EPUB spine path.
- `LocalManga` retains the backing `File`, so classification can be derived without modifying persisted book metadata.

## Classification contract

Initial conservative classification:

| Backing content | Shelf |
|---|---|
| EPUB file / EPUB collection | Novel |
| CBZ / ZIP / CBR archive | Comic |
| Image directory | Comic |
| PDF | Comic (document-style PDF support remains available) |
| Unknown or unreadable content | Keep visible in All; do not silently discard |

Do not classify based only on the presence or absence of `index.json`. Do not mutate user tags to encode shelf type.

The first implementation should expose **All / Comics / Novels** as a view filter over the existing local list. Switching shelves must preserve the same repository, IDs, reading history, bookmarks, and source linkage.

## UX requirements

1. Keep the current local library as the entry point.
2. Add a compact, accessible shelf selector: All, Comics, Novels.
3. Keep the existing import action available from every shelf.
4. Keep the current list/grid mode, sorting, search, filters, and selection/deletion behavior.
5. Empty states must explain the active shelf and offer the existing import action.
6. Do not add a new bottom-navigation destination until the in-screen shelf selector has been validated.

## Implementation sequence

### Phase 1 — Classification and filtering (implemented; CI pending)

- Added a pure local-content classifier based on the backing file type.
- Added unit coverage for EPUB, CBZ/ZIP/CBR, PDF, image directories, nested chapter folders, extension case handling, and unknown files.
- Filter the already indexed local results after list mapping; no second storage scan is introduced.
- All remains the default and unknown formats remain visible in All.

### Phase 2 — Shelf selector (implemented; UI acceptance pending)

- Added an All / Comics / Novels Material 3 segmented selector only to the local library layout; shared remote-list screens are unchanged.
- Store the selection in SavedStateHandle; no global library data is changed.
- Refresh the existing list when the selection changes.
- Search, sort and current list mode continue to use the existing list pipeline.
- Added shelf-specific empty states with import guidance.

### Phase 3 — Comic import and reading acceptance (source audit + ordering regression added)

- Existing parser supports CBZ/ZIP image archives, image folders and PDF; CBR/RAR are import formats and are repacked before local reading.
- Existing parser recursively scans chapter contents, and importer recursively copies nested directories. The shelf classifier reuses the repository's existing bounded `hasMangaContent()` scan (three levels), avoiding a full recursive walk on every list refresh. An indexed folder is still recognized immediately, even when its chapters are deeper.
- Existing page enumeration and first-cover selection both use `AlphanumComparator`; added a regression test for 1, 2, 10 ordering.
- Added the numeric-order regression test to the manual Preview Build workflow so it runs with the rest of the unit suite when that workflow is dispatched on this branch.
- Still pending: execute the workflow, verify corrupt archive behavior, and manually verify page/scroll modes, RTL, Webtoon and double-page settings on Android.

### Phase 4 — Novel import and reader acceptance (converter/parser unit coverage extended)

- Existing TXT converter tests cover UTF-8 BOM, GB18030, UTF-16, Shift-JIS/Windows-31J, chapter splitting, XHTML generation and EPUB ZIP structure.
- Existing EPUB parser tests cover XML byte-order-mark normalization; metadata, TOC and in-app chapter navigation remain part of device acceptance.
- Still pending: run the unit suite; verify EPUB metadata, TOC and chapter navigation in-app; verify scroll/page modes, resume position, font/theme settings and Android TTS.
- Verify novel downloads that retain source indexes still map to the original source and chapter IDs.

## Device acceptance

- A step-by-step Android acceptance checklist is maintained in [`COMIC_NOVEL_LIBRARY_ACCEPTANCE.md`](COMIC_NOVEL_LIBRARY_ACCEPTANCE.md), covering shelf persistence, imports, reader modes, TTS, progress, search, deletion and release evidence.

## Non-goals for this change

- No new reader engine.
- No custom TTS/model integration.
- No online source scraping or new Legado compatibility.
- No file duplication or migration.
- No destructive rewrite of the existing local index.
- No merge into `main` before device acceptance.

## Release gate

- Unit tests pass.
- Debug or preview APK builds.
- Existing import and reader regression tests pass.
- Manual Android acceptance is recorded separately; CI success must not be represented as physical-device validation.
