# RC50-F static chapter title subset

Support only bounded id.<identifier>@text and id.<identifier>@h1..h6@text rules. Preflight and runtime share the parser. The first fetched page supplies a plain-text title from an unambiguous DOM element; missing/duplicate/empty/oversized title falls back to existing directory title. No JS, network requests for title, changes to chapter identity, or cache schema changes. For title-enabled content, strip only one matching leading heading per page, preserving later headings, images and other text; clean combined body before adding a differing title once as escaped HTML. A title cannot by itself make an empty body readable. Existing directory and cache keys are unchanged; older cached entries are not rewritten. The reader header remains the directory title.

Private 55-source structural projection from the same input digest: four static title rule blockers removed; one JS title rule remains blocked. All four still have other blockers, so known blocked lower bound remains 40 and not-yet-excluded upper bound remains 15 (13 enabled). This is not production preflight or live website evidence. No private source rules published.

Five unit and two local HTTP integration test methods added, including two-page title deduplication and existing text/rich/directory cache roundtrip. Full Android CI and live source tests remain pending.
