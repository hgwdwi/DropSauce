# RC29-G integration and preview gate

Base RC28 candidate c1f1d9b. RC27 CI success; RC28 unit tests and ten source-specific regressions passed, remaining build checks pending at gate creation. RC29 A–F changes are submitted but not yet built.

Gate inherits RC28 verification, including offline LNReader fixture, all existing source, privacy, performance-declaration and localization audits. New gate verifies 10 localized string keys in each of EN/ZH/JA, including format tokens, and requires 26 named successful JUnit cases across seven classes: 22 new RC29 tests plus four existing text-chunk regressions. XML skipped, missing, failing and errored tests are not accepted. Strict Android Lint, instrumentation compilation, exact-commit preview APK, signature/metadata, SHA256 and dependency provenance remain mandatory.

Device acceptance (not performed by this workflow): collapsible directory and original chapter indices; illustration pinch/double tap and scroll preservation; webtoon long-image scrolling, low-memory cache behavior and peak RAM; CJK/emoji text boundaries and EPUB pagination/selection; optional tap navigation and offline menu; weak-network cache-first text and cancellation. No device performance metrics, private source pack test, or source availability claim. No main merge or production release.
