# RC45 — Work-level offline comic library management

## Parent
- RC44 branch: `feat/rc44-virtualized-offline-library`
- RC44 candidate SHA: `17d2b2c0e54c2c828de3b8fac6a1050f3467f821`
- Candidate branch: `feat/rc45-work-level-offline-library-management`

## Changes
- Introduce an explicit work identity tuple: source ID, source-scope fingerprint and work key.
- Group offline chapters by that identity; same-title works from another source or source configuration remain separate.
- Add a work-level selection checkbox to every visible work group.
- Selecting a work selects all of its stored chapters, including chapters outside the current page, search result or completion filter.
- Deselecting a work removes all of that work's chapter IDs from the current selection.
- Keep individual chapter selection and the existing chapter-level batch deletion flow.
- Show per-work total chapters, selected chapter count and offline size.
- Show total selected chapters and distinct selected works in the selection summary and destructive confirmation.
- Add English, Simplified Chinese and Japanese strings with an explicit accessible label.

## Tests
- Same-title work isolation across source ID, source-scope fingerprint and work key.
- Selecting all stored chapters when only one chapter appears in a search result/page.
- Partial chapter selections count the parent work once.
- Existing pagination, search and sort tests remain in place.
- Exact-commit workflow runs the complete JVM unit suite, strict Preview lint, instrumentation compilation, Android 15 offline-store/comic pipeline tests, Preview APK build and SHA-256 provenance.

## Safety and behavior
- No store schema migration: existing persisted chapter IDs remain the deletion authority.
- Deletion continues to pass only opaque chapter IDs to the existing validated store API.
- Group identity never uses title alone.
- Per-work selection intentionally spans hidden pages and active filters; the accessibility label and summary disclose the full chapter count.
- The current 60-row bounded pagination remains intact.
