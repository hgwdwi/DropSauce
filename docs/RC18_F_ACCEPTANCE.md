# RC18-F — exact candidate performance verification and acceptance

RC18 is based on RC17 candidate 94833fccf1b5084da530db6fd915b9b9b4eef349; preflight compare showed zero commits behind RC17. RC16 repair run 46563049817 and RC17 run 46563308594 both passed JVM and strict lint and were compiling instrumentation at inspection. Keep upstream gates independent and reconcile further repairs if needed.

The RC18 workflow inherits all localization and earlier verification gates. New scripts/audit_rc18_performance.py checks the sixteen named regression declarations in eight files, then checks actual Gradle JUnit XML for exactly one successful execution of each, and extracts four host-only timing summaries (20/200 rows, query/smart counts, 50 samples each). The device collector parser fixtures also run without ADB. No timing threshold is asserted because CI runners vary; no device performance claim follows from the host timing. Reports are retained for 14 days. Strict lint, instrumentation APK compilation and universal GithubPreview APK assembly remain required. Exact SHA, COMMIT.txt and SHA256SUMS.txt are collected only after prior gates pass.

Device acceptance remains pending:
- Compare exact RC17/RC18 preview builds on the same device and fixture data, with matched power/network/thermal state and onboarding completed. Run ten startup/PSS samples per version using the A collector; compare median and nearest-rank p90. No clear-cache or data deletion in the collector.
- Measure online shelf refresh, rapid repeated search, 200-book filtering and batch selection; verify exact ordering and stale-source rejection.
- Exercise online illustrated reader cached/missing/duplicate images, large PNG/JPEG, scroll cancellation, offline behavior, zoom, session cookies and peak memory; ensure native comic pipeline regression.
- Verify 64 MiB/512-file cache limits, current directory preference, atomic replacement and deletion failure, checkpoint limit/ordering and non-evicting restore, pause/prefetch cancellation and explicit flush.
- Run actual instrumentation and manual regression for RC14 backup, RC15 statistics, RC16 categories/labels, RC17 UI and accessibility.

No connected device, real-device timing, executed RC18 test result or APK at freeze. Draft PR verification only; no merge, release, schema change or new permissions. After F, RC19 will focus on migration and recovery compatibility, full functional regression and device acceptance. RC20 remains production release preparation.
