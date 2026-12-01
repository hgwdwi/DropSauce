# RC20-D — build provenance and candidate packaging

Prepared .github/workflows/rc20-preview-verification.yml, inheriting RC19 exact-SHA read-only gates. It runs for the same-repository RC20 draft PR targeting RC19 or owner dispatch, not routine intermediate pushes. F opens the candidate PR; no production upload, release, tag, signing-secret use, installation or merge in D.

New gates check RC20 release scope, documentation paths and metadata/upgrade policy fixtures. Full inherited JVM tests, RC18 and RC19 executed-result gates, strict Preview Lint and instrumentation compilation remain required. The runtime dependency graph is collected from githubPreviewRuntimeClasspath for subsequent license review (not a complete SBOM or completed compliance check).

After exactly one APK is assembled, collect_rc20_build_metadata.py verifies checkout SHA, no tracked working-tree changes, exact initialized libjxl and required nested gitlinks, actual APK signature verification, package io.github.hgwdwi.tsubakireader.preview, versionCode 84, versionName 1.2.0, min SDK 26, target SDK 37, non-debuggable manifest and present native ABI metadata. Records signer SHA-256 digests, APK hash/size, observed Java/Gradle/Build Tools versions, runner image metadata, declared NDK/CMake versions and hashes of wrapper properties and version catalog. Optional unused nested submodules may remain uninitialized; all initialized gitlinks must match. Actual installed SDK/NDK versions and ABI/device coverage beyond observed metadata still need review.

Artifact contents:
- DropSauce-RC20-preview-<12-char-SHA>.apk
- COMMIT.txt
- BUILD_METADATA.json
- RUNTIME_DEPENDENCIES.txt
- SHA256SUMS.txt covering all four files, checked again before upload.

Fourteen-day Preview artifact retention; no public release. Signature verification confirms integrity and reports certificate, not trust in an independently known production certificate. Build environment provenance is not proof of byte-for-byte reproducibility. Runner image, JDK patch and actions major tags are mutable; no dependency lock or wrapper distribution checksum was added without verified values. Independent identical-input rebuild with hash comparison, production signing and trusted upgrade validation remain pending. The collector and workflow are committed but not executed in D. Existing tracked-file strict check may surface checkout/build changes; investigate rather than relaxing it silently.

Next E: reconcile CI results, audit RC20 scope and known gaps, review distribution blockers and prepare final acceptance. F freezes exact Preview candidate and starts CI.
