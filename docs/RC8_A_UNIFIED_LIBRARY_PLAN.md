# RC8 — unified library and navigation

Base: RC7 candidate 9e6fe4247a0d1df318b04bcca60bd1b75f582062. RC7 CI is independent; any later RC7 fixes must be reconciled before RC8 acceptance.

## Audit

- LocalListFragment / LocalListViewModel use LocalShelf ALL/COMICS/NOVELS and LocalShelfClassifier over file-backed Manga records. Local filtering, selection, deletion, storage permissions and import remain owned by that repository.
- OnlineNovelShelfStore is an app-private registry keyed by source and book URL; OnlineNovelProgressStore and OnlineNovelDiskCache are independent. Source fingerprint must be checked on open.
- OnlineNovelShelfDialog provides search, sort, group, unavailable state and alternate-source operations. It is not a local Manga row.
- RC7 source search and reader are already reachable through the online shelf; neither credentials nor online URLs should enter the local file deletion or import path.

## Phases

A: define library boundaries and overview contract.
B: show online collection count, unavailable count and most recently read available online title in the existing library header; resume directly with source and entry revalidation. Local list stays intact.
C: redesign collection navigation with clear local and online destinations, empty states and restoration. Avoid duplicate dialogs.
D: unify search/filter entry UX with explicit local/online scope, preserving backend-specific capabilities. No network on a local metadata search.
E: improve compact presentation, accessibility and reader navigation. Add UI and lifecycle regression coverage.
F: freeze independent RC8 candidate, exact-commit CI, preview APK and device acceptance checklist. No TTS, no new permissions, no external sync.

## Safety and non-goals

No automatic merging of identities across sources; no conversion of online titles to fake local paths; no automatic cross-source checkpoint migration. No cloud or public release by default. Online count describes saved entries, not downloaded chapters or total local books. A recent title is only shown for an available source with a saved checkpoint. Unavailable items remain visible in the online shelf. No external requests for overview.
