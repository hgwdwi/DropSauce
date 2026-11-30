# P9.8-D — remaining API and toolchain triage

Evidence: strict preview lint run 46329325051, artifact 15337906688, commit 834019d. Review base ea66b27.

- ConfigurationScreenWidthHeight: Explore uses LocalWindowInfo container width until its actual layout measurement is available. Keep 600dp breakpoint and existing initial inset estimate.
- LocalContextGetResourceValueCall: source row uses configuration-aware resources and keys its summary cache by configuration.
- UnsafeOptInUsageError (2): explicit AndroidX opt-in on the single method using Material 1.14.0 ExperimentalBadgeUtils. This is upstream's required opt-in, not a lint suppression.
- WrongConstant: pass the same three named vibration primitives directly to the annotated vararg; no change in the haptic sequence.
- ModifierNodeInspectableProperties: set a descriptive inspector name; no change in animation behavior.

Toolchain retained: Gradle 9.8.1, AGP 9.4.1, Kotlin 2.4.21, JDK 17, targetSdk 37, minSdk 26. Original lint suggested Gradle 9.9.3 and AGP 9.5.3; these are upgrade suggestions in that report, not compatibility guarantees. Validate a separate upgrade candidate before changing pinned versions. Two historical version errors and five layout errors deferred in P9.8-C may still block strict lint. No baseline, severity override or global suppression added.

Acceptance: exact-head unit tests, full lint report, narrow/split/tablet Explore layout, language switch, filter badge attach/detach and haptic fallback on unsupported hardware. No release until verification.
