# RC20-A — product scope and release readiness

Base: RC19 e3633f868afaee0028189541393ca57f5898dd11. Branch feat/rc20-release-readiness. RC18 exact candidate 422d58c227c6454454e84a8de39a089d3b6c3558 completed CI successfully (run 46565252429, artifact 15448242434, ZIP 16,283,080 bytes, not expired at inspection). Artifact bytes/signature/device behavior not independently verified. RC19 run 46567229233 passed its four new static audit steps and was executing JVM tests.

## Frozen scope

Eight scope groups map all 40 RC19 acceptance cases exactly once: upgrade, backup, reader, library, statistics, UI, security/stability/performance, distribution. Existing features stay in scope; no new feature development unless a release-blocking repair requires it. Online Legado is a restricted experimental subset, not full compatibility. Native extensions and Google Drive sync are inherited features; actual compatibility with external services is unverified and not a new capability claim. TTS and GenieReader remain out of scope.

qa/rc20_release_scope.json is a plan only; scripts/audit_rc20_release_scope.py validates coverage and prevents using this planning document as publication approval. 31 P0 cases are NOT_RUN, including actual upgrade, restore and functional verification. The seven release gates are pending. The exact RC20 candidate must have reviewed evidence; successful preview CI does not replace it.

## Findings to resolve

- app/build.gradle currently uses production io.github.hgwdwi.tsubakireader, Preview suffix .preview, versionName 1.2.0, versionCode 84, min SDK 26, target SDK 37. Keep these unchanged in A. B must choose an upgrade-safe version and certificate policy based on real installed versions; Preview may use ephemeral debug signing. Never replace a production identity by accident.
- README still points its download button, release badges and certificate fingerprints to the original upstream DropSauce project, and contains a stale statement that online source reading is not integrated. C must separate fork and upstream documentation, correct scope and preserve attribution/license. Upstream screenshots are not proof of current fork UI. Do not present upstream APK as this fork.
- Audit actual in-app update routing before enabling distribution; upstream APK links may be incompatible with fork identity. The specific updater endpoint has not yet been inspected; no claim of an actual updater bug.
- GPLv3 LICENSE is present. Before public distribution, review corresponding source availability and third-party notices, and distinguish upstream assets and extensions from fork changes.
- No new signing key, version bump, main merge, release, tag or production APK in A. Publication requires explicit authorization, signed package checks, exact CI and actual acceptance evidence.

Next B: version and signing / installation compatibility; C: user-facing fork docs; D: build metadata and automation; E: final defect/evidence reconciliation; F: candidate packaging, separate from publication.
