# RC43-F — Comic reader stress and lifecycle verification

## Parent
- RC43-E branch: `feat/rc43e-comic-strip-tiles`
- RC43-E candidate at branch point: `2c4903e16128adaf83f6ee367f88c3a1db1d3448`
- RC43-F branch: `feat/rc43f-comic-stress-tests`

## Scope
This phase adds deterministic stress tests and Android-runtime checks for the RC43-E request gate, bounded memory cache and long-strip region decoder. It does not change the novel reader or add a new comic source adapter.

## JVM stress coverage
- 256 simultaneous requests for one page must share one fetch and release the request key after completion.
- 200 distinct page requests must never exceed three concurrent decode permits.
- 10,000 page-cache operations must stay inside the configured byte and entry budgets, including explicit trim-to-zero and reuse after trim.
- Android memory-pressure levels are mapped to deterministic cache targets: moderate running pressure retains at most 8 MiB; low/critical or UI-hidden pressure clears cached references; normal levels do not trim.
- Encoded response bodies are consumed on Dispatchers.IO, and cached image bounds are validated on Dispatchers.Default rather than the UI thread.

## Android instrumentation coverage
- Generate a 256 × 9,000 PNG strip and verify the long-strip path produces a tiled preview rather than a full-page bitmap.
- Repeat all nine region decodes 12 times (108 decoded tiles total), assert per-tile dimensions and allocation bounds, compare source/decoded boundary pixels, and explicitly recycle each returned bitmap.
- Verify an ordinary portrait page continues to use the single sampled-bitmap path and that the caller can recycle its bitmap.

## CI
- Full JVM unit suite.
- Strict Android Preview lint.
- Instrumentation test compilation.
- Android 15 / API 35 x86_64 emulator execution of the targeted comic stress instrumentation class.
- Preview APK build with exact commit and SHA-256 provenance.
- Upload test reports, emulator logcat and memory diagnostics.

## Evidence limits
- A successful emulator run proves the deterministic fixture and repeated region-decoder lifecycle test passed on that emulator. It does not prove the absence of all device-specific leaks.
- The test explicitly verifies every returned tile bitmap is recycled by its owner; it does not use a flaky absolute native-heap threshold.
- Real-device validation is still required on the user's target Android device for rapid gestures, repeated chapter entry/exit, low-memory callbacks, source/network errors and long-duration scrolling.

## Release gate
Do not merge or release until the RC43-E parent is accepted, all RC43-F CI steps pass, and target-device testing is complete.
