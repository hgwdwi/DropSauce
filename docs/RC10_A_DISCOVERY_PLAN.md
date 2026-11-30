# RC10 — discovery and collection management

Base: RC9 candidate 208a3eac71789ce1521d5fc198d63acbad6dc677. RC9 CI runs independently. Reconcile upstream fixes before promotion.

## Proposed scope
- A: inventory existing discovery, source management, saved books and reading history; define explicit query scopes.
- B: improve source discovery and search workflow; retain explicit user-selected source and bounded requests.
- C: refine search result presentation, duplicate handling and source provenance.
- D: improve collection organization and batch operations with confirmation; never delete underlying local files through an online action.
- E: improve discovery accessibility, empty/error states and recovery; no silent source switching.
- F: regression checks, exact SHA CI and preview APK.

No TTS, automatic web scraping, external synchronization or public release. Preserve existing local and online storage contracts. This is a provisional plan; changes require evidence from the implementation audit.
