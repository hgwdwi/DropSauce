# P9.9-B3 — build toolchain candidate

Base: 348413e9fb927556a9c24896116a8fe343610f6c. Last completed verification: run 46333977646 on 28ce34f (unit tests passed, 13 lint errors).

Update the pinned AGP catalog entry from 9.4.1 to 9.5.3 and Gradle wrapper distribution URL from 9.8.1 to 9.9.3. Keep Kotlin 2.4.21, KSP 2.3.12, JDK 17, JVM target 11, minSdk 26, targetSdk 37 and the existing NDK/CMake configuration.

Reference: https://developer.android.com/build/releases/agp-9-5-0-release-notes ; https://developer.android.com/studio/releases/fixed-bugs/studio/2026.2.2 ; https://docs.gradle.org/9.9.3/release-notes.html . Both target versions have release evidence. The full AGP compatibility table could not be retrieved, so this is a candidate, not a verified compatible combination.

Only the wrapper distribution URL is updated; wrapper JAR/scripts are not regenerated in this source-only change. The distribution SHA-256 is not added until its authoritative value is independently verified. Follow-up: regenerate the wrapper with the official task twice and verify its binary distribution and wrapper JAR checksums.

Acceptance: exact-head CI must resolve dependencies, compile, pass unit tests and strict lint. Then separately build the preview APK and verify native decoder ABI and device behavior. If resolution or build fails, isolate AGP/Gradle changes and revert this commit if necessary. Do not merge or release based solely on disappearance of version warnings.

No new lint suppression, baseline, SDK upgrade or application feature change in this commit.
