# RC42-D — Cross-source Comic Browser

## Parent baseline

- RC42-C branch: `feat/rc42c-css-page-content-registry`
- RC42-C commit: `f2972b62d79e721dea7d0e3e5fc472b1aad21a09`
- RC42-D branch: `feat/rc42d-comic-source-browser`

## Implemented in this increment

- Added a process-local `ComicSourceSession` so Mihon adapter instances and their native work/chapter/page references survive navigation between browser screens.
- Added a Hilt ViewModel for source discovery, selection, refresh, and bounded search.
- Added a Compose-based browser screen and an Explore overflow-menu entry.
- The browser lists enabled and disabled source descriptors, but only enabled sources can be selected.
- Search is limited to four explicitly selected sources per request; each source failure is isolated by `ComicSourceEngine`.
- Search results retain source identity and show each source's own result count and URL.
- The current result action opens the validated HTTP(S) source page in the system browser. In-app work details, chapter navigation, and reader rendering are the next increment.

## Safety and lifecycle

- Source catalogue refresh replaces the cached engine and clears the current result list.
- Normal searches reuse the cached engine, preserving adapter-local native references.
- Custom CSS sources are still checked against their persistent enabled state by the adapter before and after each operation.
- Result URLs are validated as HTTP(S), with a host and no embedded user-info, before handing them to Android's ACTION_VIEW handler.
- No persisted library IDs, download records, reading progress, or native manga identifiers are rewritten.

## Verification

- RC42-D CI runs the complete JVM unit suite, strict Preview lint, instrumentation compilation, and universal Preview APK build.
- No physical-device acceptance is claimed until the generated APK is installed and the search/detail/reader flow is exercised on-device.

## Follow-up

- Replace the temporary external-web result action with source-aware in-app details.
- Add chapter navigation and page loading through `ComicPageContentLoader`.
- Reuse the existing reader presentation and memory/preload policies where compatible.
