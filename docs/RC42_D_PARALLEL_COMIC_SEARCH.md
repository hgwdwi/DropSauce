# RC42-D — Bounded Parallel Comic Search

## Parent

- RC42-C: `feat/rc42c-css-page-content-registry`
- RC42-D branch: `feat/rc42d-parallel-comic-search`

## Changes

- Search up to four selected comic sources concurrently.
- Preserve the exact source selection order in the returned sections.
- Enforce a 30-second per-source timeout.
- Report a timed-out source as `TIMEOUT` without discarding successful results from other sources.
- Keep disabled sources as explicit `DISABLED` sections without starting network work.
- Keep unexpected source failures isolated as `REQUEST_FAILED`.
- Propagate parent coroutine cancellation rather than converting cancellation into a source error.
- Retain existing query/source/result validation and per-source result caps.

## Tests

- Existing source-order and result-cap tests.
- Existing disabled-source, failure-isolation, and cancellation tests.
- New test: a slow source times out while a fast source still returns its result.

## Scope boundary

This improves the comic-source engine's search execution path. It does not yet replace the application's existing Explore or global-search UI. The next integration step is to expose comic source selection and result sections in the comic-specific discovery screen, then route selected works into the existing comic detail/reader pipeline.

## Verification

The RC42-D workflow runs JVM unit tests, strict Preview lint, instrumentation compilation, and Preview APK build against the exact commit SHA.
