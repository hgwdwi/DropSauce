# RC43-I — Continuous comic chapter navigation

## Parent
- RC43-H branch: `feat/rc43h-comic-reading-progress`
- RC43-H head at branch point: `9bca97f247c9d4e99a08bac8cb6f7d7d36b1046e`
- RC43-I branch: `feat/rc43i-comic-chapter-navigation`

## Scope
Allow a reader to move directly between adjacent chapters without returning to the source directory. The source's own chapter-directory order is preserved; no inferred sorting is applied.

## Behavior
- Previous/next page controls keep their normal behavior inside a chapter.
- At the first page, the previous control becomes Previous chapter when a preceding directory entry exists.
- At the last page, the next control becomes Next chapter when a following directory entry exists.
- In right-to-left mode, a right swipe at the final page advances to the next directory chapter; a left swipe at the first page returns to the preceding chapter.
- In left-to-right mode, the corresponding swipe directions are reversed.
- Chapter boundaries remain disabled at the beginning/end of the source directory.
- Chapter loading reuses the currently selected source engine and validates that the registered source is still enabled.
- Before switching, the reader closes and reloads the selected chapter's page list. If a saved checkpoint exists, the exact page URL is restored; otherwise the chapter starts at page 1.
- Registry progress is refreshed before resolving the next chapter, so the latest page checkpoint is not lost between transitions.
- Reading direction and the auto-save opt-out are retained across adjacent chapter transitions.
- A failed chapter load reopens the current chapter instead of leaving the reader blank.

## Automated coverage
- Chapter index bounds and single-chapter works.
- Invalid chapter index/direction rejection.
- RTL/LTR chapter-boundary swipe mapping.
- Existing page navigation, resume and registry tests.
- Full JVM unit suite, strict Preview lint, Android instrumentation compilation and exact-commit Preview APK.

## Evidence limits
The navigation policy is unit-tested and the Compose/host integration is compiled by CI. Real source chapter ordering, network failures during chapter transition, and swipe/scroll interaction still require target-device validation.

## Release gate
Do not merge or release until RC43-F, RC43-G and RC43-H parent checks are accepted, all RC43-I CI steps pass, and chapter transitions are exercised on the target Android device.
