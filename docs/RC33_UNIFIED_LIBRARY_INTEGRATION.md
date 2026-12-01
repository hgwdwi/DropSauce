# RC33 unified library integration

## Scope

- Add a read-only overview for local files, native favourites and the Legado online shelf.
- Keep collection counts independent. Collections may overlap; do not claim a deduplicated grand total.
- Preserve unknown local formats and broken/missing favourite sources as a separate count rather than classifying them as comics or novels.
- Apply the safe-content setting consistently to local files and favourites; omit the online-shelf summary when source ratings cannot be established.
- Apply the existing safe-content setting. When source ratings are unavailable, omit the online-shelf summary in safe-only mode.
- Add a resume-cache evidence filter to the saved online-novel shelf. It reports file presence only; it does not claim that text or images are complete or available offline.
- Show other saved entries with the same normalized title, ranked by title/author evidence. This is metadata-only comparison; each edition retains its own source identity and reading position.

## Non-goals and safety boundaries

- No remote source requests from the library overview.
- No source credentials, source packs or external plugin payloads are bundled.
- No cross-source deduplication, automatic edition linking, progress migration or checkpoint merging.
- Existing library, favourites and reader screens remain the owners of mutations.

## Automated verification

The RC33 gate runs inherited RC5–RC32 audits, all JVM tests, the RC33-specific resource/source audit, strict Android Lint, instrumentation compilation, Preview APK build and APK provenance checks. The Preview is not a production release.

RC33-specific JVM regressions cover:
- same-title edition evidence and stable identity,
- resume-cache filtering composed with existing shelf filters,
- independent local/favourites inventory counts.

## Device acceptance still required

1. Open the library overview from the local library and favourites menus.
2. Compare local, favourites and online counts; verify unknown local formats remain separate.
3. Enable safe-content-only mode and confirm the online summary is omitted.
4. Filter the online shelf by cache present, absent and unknown; confirm the filter does not trigger source requests.
5. Open same-title saved editions; verify author conflicts are clearly labelled and each candidate opens its own source-bound entry.
6. Confirm no reading position, bookmark or checkpoint changes when viewing the overview or edition comparison.
