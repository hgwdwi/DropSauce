# RC15-F — candidate build and acceptance

Base RC14: 94fcef56926d1907b0ded37de102f979df37b992. Before adding F-stage files, RC15 was 49 commits ahead, zero behind; no additional RC14 fixes were present. RC14 itself still requires independent CI/device acceptance.

Preflight: 27 referenced statistics strings in each of English, Simplified Chinese and Japanese, zero missing/unused/duplicate entries, matching format placeholders (static connector-source inspection). The added Python audit independently checks resource parity and 15 JVM plus 2 Android test declarations on CI. The exact NativeStatsWriteGate.kt blob 04bd9c3d49576c88fa7a765e9a0116b6ae19e7e9 was compiled with Kotlin/JVM 1.9.0 and bundled coroutines in a standalone environment; stale-generation rejection and in-flight write serialization both passed. This confirms those two checks in F, not a complete repository build or JUnit execution.

CI gates: inherited Chinese/online-reader/library/import audits, RC15 audit, full JVM tests, strict preview Lint, Android instrumentation compilation, shrink-enabled preview APK and exact candidate SHA/checksum artifact (14-day retention). Build logs and reports retained on failure. Instrumentation compilation does not mean device execution. Do not claim a successful preview without the exact SHA artifact and successful workflow.

Device acceptance (not executed):
- Native EPUB/comic and online/cached-only reading: foreground vs background, loading/error/directory/settings, rotation, long idle, clock changes, rapid stats/incognito toggles; note that elapsed time is not measured attention.
- Daily/week/month union, overlapping sessions, local midnight/DST, current date, calendar navigation, zero/future dates, empty native library with online records, duration coverage labels.
- Goals off, 1–600 minutes, invalid values, save/restart, clear retains goal, accessible/narrow/large-text layouts and dark theme.
- Native and anonymous stats clearing, in-flight writes, failures, source/history deletion boundaries, no-backup directory, old native archive compatibility; no cross-store atomic guarantee.
- Unified duration widget and intentionally native streak widget, refresh behavior, upgrade from RC14 and all previous reader/import regressions.

No TTS, automatic cloud sync, main merge, public release or production signing. Device acceptance, CI status and artifact existence remain to be checked; reconcile fixes before promotion.
