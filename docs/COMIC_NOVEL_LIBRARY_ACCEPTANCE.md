# Comic / Novel Library — Android Acceptance Checklist

This checklist is for a real Android install. CI success is not a substitute for these checks.

## Test setup

- Install the preview APK alongside the regular app (the preview application ID is separate).
- Use disposable test copies; do not use the only copy of personal books.
- Keep at least one existing local download with reading progress to verify that this feature does not reset history.
- Record device model, Android version, APK commit SHA and test date.

## Shelf selector

- [ ] Local library shows **All / Comics / Novels** above the list.
- [ ] All is selected on a fresh install.
- [ ] Selected shelf survives leaving the screen, process recreation and app restart.
- [ ] Switching shelves refreshes results without changing sort order, list/grid mode or active search/filter settings.
- [ ] Selector remains visible and usable in list, detailed-list, grid and cover-only modes.
- [ ] Selector does not appear on remote source lists.
- [ ] Empty Comics and Novels shelves show the correct explanation and the existing import action opens the import dialog.
- [ ] TalkBack announces each selector option and its selected state.

## Comic import and reading

- [ ] Import a CBZ containing numbered pages 1, 2 and 10; verify natural page order.
- [ ] Import a CBR; verify it is repacked and opens as a local comic.
- [ ] Import a ZIP image archive; verify the cover and all pages.
- [ ] Import a folder with loose images.
- [ ] Import a folder with nested volume/chapter folders within the repository's supported three-level discovery depth; also verify an indexed manga folder remains classified correctly when chapter files are deeper.
- [ ] Import a PDF; verify cover, page navigation and PDF outline/chapter handling where present.
- [ ] Verify corrupt/unsupported archives fail visibly and do not leave a broken partial entry.
- [ ] Verify RTL, Webtoon/vertical scroll, page mode, double-page mode and page-fit settings.
- [ ] Verify reading progress resumes after closing and reopening the same title.

## Novel import and reading

- [ ] Import an EPUB with metadata, cover, multiple spine items and a TOC.
- [ ] Verify title, author, cover, chapter order, TOC navigation and internal links.
- [ ] Import UTF-8 TXT and a GB18030 TXT fixture; verify Chinese text is not garbled.
- [ ] Import a folder containing multiple TXT files and verify each becomes a separate book.
- [ ] Verify EPUB scroll/page modes, font size, line spacing, margins, theme and screen orientation.
- [ ] Verify Android TTS starts, pauses, resumes and advances chapters without losing reading position.
- [ ] Verify reading progress resumes after app restart.

## Existing library integrity

- [ ] Existing downloaded manga remains in All and Comics as appropriate.
- [ ] Existing downloaded EPUB novel remains in All and Novels.
- [ ] Existing source linkage, chapter IDs, bookmarks and reading progress remain intact.
- [ ] Search and tag filters work within each shelf.
- [ ] With a test library where the first loaded page has no items for the selected shelf but a later page does, scrolling still loads the later page instead of showing a premature empty state.
- [ ] Multi-select and deletion still work; delete only disposable test imports.
- [ ] Unknown formats remain visible in All and are not silently assigned to either shelf.
- [ ] Mixed EPUB + comic source folders are imported as separate novel and comic entries where the importer supports splitting.

## Evidence to attach to the PR

- [ ] Screenshot of All, Comics and Novels shelves.
- [ ] Screenshot of an imported comic open in the reader.
- [ ] Screenshot of an EPUB TOC and a novel chapter.
- [ ] Build artifact name and SHA-256 from the Actions summary.
- [ ] Device/OS details and any failed steps with logs.

## Release decision

Do not remove Draft status or merge until the automated unit-test + preview-build workflow passes and the applicable device checks above are recorded.