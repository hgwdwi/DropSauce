# RC14 — library backup and recovery

Base RC13: 2f3dce69fb0bd92c3ea7bf1f1b2d8da26f29347b. Reconcile any upstream CI fixes before promotion.

Provisional stages:
- A: audit existing backup, restore, export, history, favorites, bookmarks, local library and Legado stores; reuse supported formats rather than duplicate them.
- B: backup inventory and explicit scope selection, with format/version and storage limits.
- C: integrate missing supported library metadata into backup, with credential and sensitive data exclusion by default.
- D: restore preview, compatibility validation, conflict handling and non-destructive restore policy.
- E: failure recovery, cancellation, integrity tests and accessibility.
- F: exact-SHA CI verification and preview APK.

No automatic cloud upload, credential export, deletion of originals, TTS, main branch merge or public release. Actual additions depend on existing backup implementation and compatibility audit. Do not claim transactional restore without proving it.
