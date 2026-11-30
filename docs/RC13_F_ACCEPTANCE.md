# RC13-F — candidate acceptance

Original RC12 freeze ea696f6d2b5d363863b510802841effda1f19a13. RC12 regression fix 6413ccecff02c0e77d232bb146d2dc1f1b35896e applied identically to RC13 at 7cb4ccd8a1c86dcf305b51a7e2f7e8851314ed13. RC12 replacement CI unit tests passed; strict lint in progress at freeze. The upstream commit is not an ancestor; equivalent file patch has been reconciled. Reconcile any further fixes before promotion.

Exact candidate CI: Chinese localization, online reader, unified library and native reader/import resource audits; full JVM tests (9 new RC13 declarations), strict preview Lint, instrumentation compile, shrink-enabled preview APK and exact-SHA checksum artifact. 25 new native reader resource keys per locale, no unused or undefined references in the modified sources. Instrumentation compilation is not execution.

Device gates (not executed):
- EPUB typography presets, letter spacing, scroll and paged layout, position restore/reflow, publisher styling, custom font and narrow configuration sheet.
- Directory search and current marker, numeric chapter lookup, progress guard, current chapter slider, highlight search/jump/confirmed deletion, stale navigation.
- Comic original page number jump, first/last, RTL, double pages, split pages, vertical and webtoon mode changes, progress and PDF menu exclusion.
- Oversized or malformed EPUB entry, sampled images, image limit, missing illustration, failed chapter/retry, local incremental full-text search and cancellation, remote loaded-only search, stale results and accessibility.
- RC12 import regression, RC11 offline reader, local and online reader regressions and compatible preview upgrade.

Limits: no whole-book memory quota, local search may retain all chapters, illustration limits can omit some images, position slider selects text offsets rather than exact screen coordinates. No added TTS, no merge or release. Preview artifact retention 14 days.
