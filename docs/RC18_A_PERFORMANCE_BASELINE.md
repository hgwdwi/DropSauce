# RC18-A — performance baseline and source audit

Base: RC17 candidate 94833fccf1b5084da530db6fd915b9b9b4eef349. RC16 repair run 46563049817 and RC17 run 46563308594 were in progress at inspection. Reconcile later upstream repairs before RC18 freeze.

## Repeatable measurement

scripts/benchmark_rc18_device.py is an opt-in, standard-library ADB collector. Use the same installed preview package, device, starting tab, completed onboarding, local fixture library, network state, power mode, thermal conditions and settling interval when comparing candidates. Finish current reading/sync first. It repeatedly force-stops only the selected package and starts its resolved launcher using am start -W; it does not install, clear app data/cache, root, change system settings or collect book titles, source URLs or device serials. Commit SHA is operator supplied, not independently attested. The launch-state field may be unavailable on older Android versions; absence is recorded. PSS is sampled from a single main process after settling, not all auxiliary processes or peak memory. Startup timing is Activity Manager timing, not time-to-interactive. The final app remains open. First run the parser fixtures:

    python scripts/benchmark_rc18_device.py --self-test

Example command for the available RC15 Preview (install the exact artifact beforehand):

    python scripts/benchmark_rc18_device.py --package io.github.hgwdwi.tsubakireader.preview --commit bf76e322b3ea204e18d493f241452f04fdba451c --trials 10 --allow-force-stop --out build/rc15-device-baseline.json

For RC18, use its eventual exact verified SHA and a different output filename. Compare median and nearest-rank p90 TotalTime and PSS; retain every trial and mark incomplete runs as failures. Do not compare measurements with different fixtures or devices. Test first with airplane mode/local fixtures; separately measure network-enabled runs without changing conditions between candidates. A force-stop does not clear filesystem caches. This is not a clean-install benchmark.

OnlineShelfPerformanceBaselineTest exercises 20/200 synthetic entries (200 is the existing online shelf cap), validates exact query results and selected smart counts, warms up then records 50 samples each for query and collection count. No timing threshold is asserted; JVM host timing is not Android UI latency. Run:

    ./gradlew :app:testGithubDebugUnitTest --tests '*OnlineShelfPerformanceBaselineTest' --console=plain --info

## Source observations — hypotheses, not measured bottlenecks

- MainActivity performs theme/layout/navigation setup and deliberately holds the Android 12+ splash for its intro duration. MainViewModel already starts extension initialization on IO. Separate splash policy from actual startup work; measure before changing scheduling or animation. Preserve onboarding and navigation.
- OnlineSmartShelf.summarize currently recomputes calendar windows for each entry/collection; OnlineNovelShelfQuery allocates pairs, search-field lists and lowercase sort keys repeatedly. The cap is 200 entries, so measure before optimizing. Preserve Unicode matching, ordering, group/label semantics and exact snapshots.
- OnlineLibraryOverviewLoader already runs disk work on IO, resolves local registered sources and reads saved checkpoints. LocalListViewModel already uses a classifier and mapped list presentation. Avoid duplicate caching without invalidation evidence.
- OnlineNovelIllustrations already validates origin, uses a 12 MiB LRU and downsamples to a nominal 1600px long edge. One Mutex serializes cache hits, decode and network. Evaluate bounded concurrent in-flight work, cancellation and peak bitmap retention; do not weaken same-origin checks or offline behavior.
- OnlineNovelDiskCache already bounds bytes/files, fsyncs staged writes, prioritizes directory retention and uses a global guard. Each write scans and sorts recognized entries. Evaluate metadata collection and sorting only when eviction is needed, preserving exact budget, ordering, atomic moves and failure semantics.

## RC18 work order

B: startup/overview load scheduling and observable timings, preserving splash and user settings unless measured evidence supports changes.
C: query/collection CPU and list rendering with equivalence tests.
D: image decode and bounded memory/concurrency.
E: cache writes and background scheduling; verify privacy, cache quotas and cancellation.
F: exact-SHA CI, inherited strict gates, baseline reports and preview packaging; compare actual device measurements before claiming gains.

No real device is connected to this session. No parser self-test, JVM benchmark, Gradle build, or baseline timing was executed in this stage; tools and test declarations are committed for subsequent execution. No performance improvement is claimed. No schema, permissions, main merge or release changes.
