# RC43-H — Comic reading progress restore

## Parent
- RC43-G branch: `feat/rc43g-comic-swipe-navigation`
- RC43-G head at branch point: `01026e2e65b2a510eb11fcf0dfbf3efab7044e1e`
- RC43-H branch: `feat/rc43h-comic-reading-progress`

## Scope
Make the existing source-scoped page checkpoint useful as a default reading workflow. Restore the exact saved image URL when reopening a chapter and checkpoint each successfully displayed page automatically.

## Behavior
- On reader entry, resolve the saved page URL against the currently loaded chapter page list.
- Page identity is URL-based, not ordinal-based, so reordering a chapter's image list does not silently resume on a different page.
- If the saved chapter differs, the saved image is missing, or no checkpoint exists, use the caller-provided initial page index.
- Clamp the fallback index to the current chapter's valid page range.
- Reject empty chapters rather than inventing a page index.
- Auto-save is enabled by default for saved books. The existing reader checkbox remains an explicit opt-out.
- Checkpoint only after the selected page has loaded successfully; the registry continues to validate source ownership and same-origin page URLs.
- Existing registry JSON format remains version 1; no migration is required.

## Automated coverage
- Exact saved-page restore.
- URL-based restore after page reordering.
- Fallback for another chapter and missing saved page.
- Bounded fallback index.
- Empty-chapter rejection.
- Full JVM unit suite, strict Preview lint, Android instrumentation compilation and exact-commit Preview APK.

## Evidence limits
The registry selection and persistence policy are covered by JVM tests. CI compiles the Compose integration. Physical process-death/force-stop behavior and the end-to-end reader launch path still require Android runtime validation.

## Release gate
Do not merge or release until RC43-F and RC43-G parent checks are accepted, all RC43-H CI steps pass, and the reader is verified on the target Android device.
