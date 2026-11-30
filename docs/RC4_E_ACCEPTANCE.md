# RC4-E: illustrated reading acceptance

Status: **pending execution**. Code and test definitions are not evidence of passing tests.

## Automated gates

Use the exact candidate SHA on `feat/rc4-light-novel-illustrations`. The RC4 illustration verification workflow checks Chinese resources, JVM unit tests, strict preview lint, and builds the instrumentation test APK and preview APK only if earlier checks succeed. A downloadable preview artifact is not a release. Record the run URL, full SHA, test count, lint result, APK SHA-256 and application ID (`io.github.hgwdwi.tsubakireader.preview`).

## Android decoder (debug instrumentation)

From a clean checkout of the same SHA with SDK, JDK 17, NDK 28.2.13676358 and CMake 3.31.6 installed:

```powershell
git submodule update --init --recursive
adb devices
.\gradlew.bat :app:connectedGithubDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=org.koitharu.kotatsu.legado.IllustrationDecoderInstrumentedTest" --stacktrace
```

Require all four cases to pass on the device: real PNG/JPEG bounds and asset checks, non-image HTML, and signature-only PNG. Bounds inspection is not full pixel decoding and does not prove every malformed file is rejected. Keep the Gradle output and connected test report. Debug instrumentation and the shrunk preview have different application IDs; test both, do not substitute one for the other.

## Preview device checklist

Use a controlled or authorized HTML-preserving source with same-origin images. Record OS/device model and candidate SHA. Avoid real account credentials in evidence.

| ID | Test | Expected |
|---|---|---|
| E3-01 | Fresh install, launch in Chinese | Preview installs alongside the existing app; library opens |
| E3-02 | Import local TXT, EPUB, and CBZ | Existing reader and library shelves remain usable |
| E3-03 | Search source and open chapter directory | Directory and original text-only action remain usable |
| E3-04 | Save one illustrated chapter with text before/between/after PNG/JPEG | Correct image order and readable text |
| E3-05 | Save first N chapters with duplicate image URLs | Chapter order and all image occurrences preserved |
| E3-06 | Enable airplane mode, force-stop, reopen imported book | Text and images render offline |
| E3-07 | Change font, theme, orientation; reopen | Readable images; progress restored |
| E3-08 | Use a missing or non-image same-origin asset | Explicit error; no incomplete library entry; text-only save remains available |
| E3-09 | Use external-origin image | External image omitted; no external fetch |
| E3-10 | Cancel import during download and reopen library | No half-imported book; application remains responsive |
| E3-11 | Delete imported illustrated book | Library entry disappears; other books remain intact |

Mark each PASS/FAIL/BLOCKED/NOT RUN with evidence. Do not sign off a device gate based on source inspection or an emulator alone.

## Scope

No new source compatibility, remote image gallery, TTS, main-branch merge, or public release in this phase. RC5 continuous online reading follows RC4 acceptance. Cross-origin/CDN images remain unsupported. 
