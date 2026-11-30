# RC12 — local import and library management

Base RC11: d3dc834f56c94cdbe7d3278efab8c386fa035a8f. Reconcile upstream CI fixes before promotion.

Provisional implementation stages:
- A: audit existing TXT, EPUB and comic import paths, storage ownership, format support and failure handling.
- B: explicit multi-file selection and preflight summaries; reject unsupported inputs without destructive conversion.
- C: improve TXT encoding detection, chapter segmentation and import preview with bounded processing.
- D: improve EPUB/comic metadata handling and local library duplicate detection, preserving original files and user progress.
- E: import queue feedback, cancellation, failure recovery, storage safeguards and accessibility.
- F: exact-SHA verification and preview APK.

No TTS, automated network fetching, DRM circumvention, deletion of user originals or public release. Specific format additions and behavior depend on the implementation audit.
