# RC5-F acceptance and preview build

## Evidence status

Static review at starting head e2d10f2: RC5 is 55 commits ahead, 0 behind RC4, 27 changed files. All 41 online-reader strings in each of English, Simplified Chinese and Japanese are unique and referenced; no missing keys or positional d/s placeholder differences. This was a connector-side resource/reference comparison, not Android resource compilation.

RC5 contains 18 new JVM test definitions and 10 Android instrumentation test definitions across seven classes. Counts are definitions, not passing results. The RC4 baseline includes further tests. Full Gradle, strict lint, R8, Android runtime and physical-device checks remain pending.

RC5-F adds the strict resource audit to the existing default-branch-visible Preview Build workflow, instrumentation compilation gate, exact-commit universal APK packaging and SHA-256 manifest. Also preserves cached-only fallback mode on recreation. No default-branch modifications, release, or merge.

## Cloud build (repository owner)

Run the existing **Preview Build** workflow, select branch `feat/rc5-online-novel-reader`. Do not select main or an RC4 APK. The branch-specific RC5 verification workflow may not be available in the manual dispatch UI because it does not exist on the default branch.

```powershell
gh workflow run preview-build.yml --repo hgwdwi/DropSauce --ref feat/rc5-online-novel-reader
gh run list --repo hgwdwi/DropSauce --workflow preview-build.yml --branch feat/rc5-online-novel-reader --limit 5
```

Record the actual run ID and head SHA; inspect jobs, test XML, lint and artifact. The connector's commit-workflow endpoint is PR-filtered and does not establish absence of push/manual runs. If owner guard skips jobs, the run is not a pass.

Required artifact: exactly one preview APK with COMMIT.txt and SHA256SUMS.txt. Preview app ID io.github.hgwdwi.tsubakireader.preview. APK compilation and test APK compilation are not device testing.

## Local validation

Use a clean checkout of the candidate SHA, JDK 17, configured Android SDK, NDK 28.2.13676358 and CMake 3.31.6. From repository root:

```powershell
git submodule update --init --recursive
python scripts/audit_zh_localization.py --strict-resources --out build/zh-audit.json
python scripts/audit_rc5_reader.py
.\gradlew.bat :app:testGithubDebugUnitTest :app:lintGithubPreview :app:assembleGithubDebugAndroidTest :app:assembleGithubPreview --no-daemon --stacktrace
adb devices
.\gradlew.bat :app:connectedGithubDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.package=org.koitharu.kotatsu.legado" --no-daemon --stacktrace
```

Check exit code after each command; retain reports, do not proceed on a failure. The Android instrumentation runs on the debug application; manually test the separate shrink-enabled preview APK.

## Device release gates

| ID | Required check |
|---|---|
| F01 | Install preview alongside prior application, launch and navigate local library |
| F02 | Local TXT, EPUB, CBZ import, reading history, progress and delete |
| F03 | Supported Legado source import/search/directory and existing RC4 EPUB illustrated import |
| F04 | Online full-length text, next/previous and jump beyond chapter 200 |
| F05 | Network error retry preserves previous chapter and reading anchor |
| F06 | Cached-only source/book reopening in airplane mode, uncached chapter unavailable |
| F07 | Cached-only fallback survives rotation without contacting network |
| F08 | Prefetch opt-in, cancellation and cache deduplication |
| F09 | Cache isolation, per-source clear and invalid content handling |
| F10 | Inline PNG/JPEG order, repeat images, image-only chapter, retry |
| F11 | Offline illustrations, failed image placeholder, full-window zoom/pan/reset |
| F12 | Reading settings, four themes, CJK fallback, margins, line spacing, immersive recovery |
| F13 | Close/reopen, rotation, chapter reorder, missing chapter and consecutive image block anchor |
| F14 | Chinese/English/Japanese strings, large fonts, landscape and accessibility |
| F15 | Memory and cache budgets under long chapters and consecutive large images |

Record PASS/FAIL/BLOCKED/NOT RUN, device/OS, candidate SHA and evidence for each. All gates are NOT RUN at authoring. RC4 independent acceptance remains a prerequisite for merge. No claims of universal source compatibility, cross-origin CDN support or complete offline downloads.
