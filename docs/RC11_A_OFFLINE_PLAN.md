# RC11 — offline library and download management

Base: RC10 candidate 737fc0e69ac393421a6c8148019a3827476f4eb9. Reconcile subsequent upstream fixes before promotion.

Provisional scope:
- A: inspect existing disposable chapter/image caches, local imports, offline reader and storage budgets.
- B: expose cache inventory, chapter coverage and storage usage; clearly distinguish cached content from durable downloads.
- C: explicit bounded multi-chapter downloads with progress, cancellation and retry; respect source limits and cached-only behavior.
- D: offline library entry point, availability filters and per-book cache maintenance, preserving shelf, bookmarks and progress.
- E: storage safeguards, error recovery and accessibility; distinguish completed, partial and failed downloads.
- F: exact-SHA verification and preview build.

Do not claim cache permanence, execute automatic background downloads, bypass source restrictions, or change local-file ownership. No TTS or public release. The detailed implementation plan depends on the cache and network audit.
