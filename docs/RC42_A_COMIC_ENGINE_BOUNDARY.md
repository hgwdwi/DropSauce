# RC42-A — Independent Comic Engine Boundary

## Baseline

- Base branch: `feat/rc41e6-main-integration`
- Base commit: `b8c000582ebef37fd90da7003c1fa6a3e5993c65`
- Scope: establish the comic-source contract and route the existing custom CSS manga search, chapter directory, and page-list discovery through it.
- No native reader, shelf schema, novel-source, or reading-progress migration is included.

## Architecture decision

The repository currently has one Android Gradle application module (`:app`). RC42-A therefore creates a strict Kotlin package boundary first; it does not claim to create a separate Gradle subproject. A Gradle subproject can be evaluated after dependencies and ownership are separated from Android UI and persistence.

The new engine boundary is:

- `org.koitharu.kotatsu.comic.source`: source metadata, work/chapter/page models, adapter contract, and orchestration.
- `org.koitharu.kotatsu.comic.source.adapter.*`: implementations for individual source ecosystems.
- `org.koitharu.kotatsu.comic.source.adapter.customcss`: the temporary bridge to the existing restricted CSS manga-workshop implementation. This is not full Legado source-rule compatibility.
- `org.koitharu.kotatsu.legado`: remains the owner of Legado novel rules and the legacy manga-workshop UI/persistence until later migration steps.

The generic comic engine imports no Legado classes. Only the custom-CSS adapter imports the existing workshop implementation. Novel rule parsing is not used as a manga parser; full Legado manga-rule compatibility remains a later adapter.

## Adapter contract

Every adapter exposes:

- stable source ID and display name;
- source kind, enabled state, trust classification, and declared capabilities;
- search returning source-scoped works;
- directory retrieval returning source-scoped chapters;
- page-list retrieval returning ordered source-scoped pages.

The shared models intentionally do not expose extension implementation objects, cookies, arbitrary JavaScript, or raw request headers. Each adapter remains responsible for its own transport, authentication, parsing, redirect policy, and content-license checks.

## Engine invariants

1. Only explicitly selected source IDs are queried.
2. Search selection is bounded to four sources and executed sequentially.
3. Each source contributes at most 20 visible results while retaining its pre-cap total count.
4. A disabled source is reported as disabled and is not invoked.
5. A source request failure is isolated; successful sources still return results.
6. Coroutine cancellation is propagated and is never disguised as a source failure.
7. Work, chapter, and page identities must remain attached to their originating source.
8. Chapter/page results are checked for duplicate URLs and page-order integrity.
9. The custom-CSS adapter rechecks both UI eligibility and source enabled state before and after network operations.

## Compatibility

The existing `MangaWorkshopBatch.Section` shape and current UI entry points remain unchanged. Both global multi-source search and the single-source workshop flow now delegate search, chapter-directory retrieval, and page-list discovery through `ComicSourceEngine`, then map the generic results back to the legacy UI model. The Compose reader UI remains unchanged. Its image-byte fetch/decode path still uses the custom CSS workshop implementation; it does not parse source HTML or discover chapter/page URLs. A source-neutral page-content loader is a required follow-up before Mihon/native adapters can use this same reader end to end.

## Verification

- `ComicSourceEngineTest` covers selected-source order, bounded result counts, disabled-source handling, failure isolation, cancellation propagation, source identity routing, and page ordering.
- Existing Manga Workshop and novel tests remain part of the full regression suite.
- The RC42-A workflow runs the complete JVM unit suite, strict Preview lint, instrumentation compilation, and Preview APK build.
- This commit does not claim live source connectivity, extension installation, or device acceptance. Those remain explicit later gates.

## Next

- RC42-B: add the Mihon extension adapter behind the same contract and define a source-neutral page-content loader so extension-specific image URLs/headers/decryption can reach the shared reader.
- RC42-C: implement the Legado-to-comic rule compatibility adapter as a distinct parser, with unsupported dynamic rules reported explicitly.
- RC42-D: attach verified license/attribution and content-rating metadata to source records.
