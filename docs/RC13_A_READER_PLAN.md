# RC13 — local reader experience

Base RC12: ea696f6d2b5d363863b510802841effda1f19a13. Reconcile upstream fixes before promotion.

Provisional stages:
- A: audit local EPUB/TXT rendering, comic reading controls, navigation and existing preferences; identify gaps rather than duplicate existing features.
- B: improve local novel typography and reading settings, with bounded preferences and preview.
- C: local novel chapter navigation, reading position and bookmark integration using existing history where possible.
- D: comic reader navigation and layout improvements based on the current implementation; preserve existing gestures and settings.
- E: accessibility, error recovery, compatibility and regression checks.
- F: exact-SHA CI and preview APK.

No TTS, automatic network access, destructive migration, merge or public release. Detailed implementation depends on the audit.
