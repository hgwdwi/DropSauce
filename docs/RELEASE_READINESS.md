# TsubakiReader release readiness

This checklist separates repository/CI work from Android-device and real-provider acceptance. A green build is necessary but does not establish real-world source compatibility.

## Repository and CI gate

- [ ] The PR head SHA matches the commit validated by GitHub Actions.
- [ ] `:app:testGithubDebugUnitTest` passes with no failed, ignored, or skipped tests unless explicitly justified.
- [ ] `:app:lintGithubDebug` completes; every new warning is reviewed and either fixed or documented with a narrow suppression.
- [ ] `:app:assembleGithubDebug` succeeds and the expected APK artifact is uploaded.
- [ ] Test reports and APK are attached to the same workflow run and retained for the expected period.
- [ ] The PR remains Draft until the device acceptance gate is complete.
- [ ] The feature documentation matches the implemented subset and does not claim full Legado compatibility.

## TXT / EPUB acceptance

- [ ] UTF-8, UTF-8 BOM, UTF-16LE/BE BOM, GB18030, Shift_JIS, and Windows-31J/CP932 fixtures decode as expected.
- [ ] Explicit malformed encodings fail without leaving a partial EPUB in the local library.
- [ ] Mixed-language Chinese/Japanese samples preserve text, punctuation, indentation, emoji, and supplementary Unicode characters.
- [ ] Chapter-heading fixtures include Chinese chapter/volume/extra-story forms and Japanese prologue/episode/epilogue forms.
- [ ] Large files, empty files, malformed input, and files with no detected chapter body fail cleanly.
- [ ] Generated EPUB has a stored first `mimetype` entry, valid XML, a navigation document, and the expected language metadata heuristic.
- [ ] Multi-file and top-level TXT-folder imports report partial failures without losing successfully imported books.

## Legado source acceptance

- [ ] Import review rejects malformed JSON, unsupported source types, missing required rules, unsupported script fields, invalid URLs, invalid ports, and credential-bearing source URLs.
- [ ] Only a source explicitly saved by the user is written to the app-private source registry.
- [ ] The supported rule subset, unsupported expressions, and source trust requirements are clearly disclosed.
- [ ] MockWebServer tests cover GET/POST search, bounded URL/body/header handling, source-isolated cookies, same-origin redirects, AJAX, and pagination cycles/limits.
- [ ] Cross-origin book links, redirects, and AJAX requests fail closed.
- [ ] HTTP source traffic is clearly identified as unencrypted; HTTPS is recommended.
- [ ] Offline export remains limited to the documented preview/first-ten-chapter workflow.

## Device and provider gate (intentionally pending)

- [ ] Install the exact APK produced by the validated PR-head workflow on a supported Android device.
- [ ] Check import picker behavior, URI permissions, foreground notification behavior, process recreation, and local-library persistence.
- [ ] Check reading layout, progress/resume, fonts/themes, page/scroll modes, and Android TTS.
- [ ] Check a small set of trusted Legado sources from different providers; record source JSON version, date, supported rules used, and observed failures.
- [ ] Verify anti-bot challenges, TLS behavior, redirects, cookies, and provider-specific response encodings separately.
- [ ] Confirm no unexpected external requests occur before a user selects a saved source and starts a search/preview action.

## Security and provenance notes

- The base application's Android network-security configuration currently permits cleartext traffic globally and trusts system plus user-added CAs. This branch does not change that inherited app-wide policy. Same-origin restrictions do not encrypt HTTP traffic or eliminate trust placed in user-installed CAs.
- Imported source JSON is user-provided configuration. Import only sources from providers you trust; do not commit personal source collections, credentials, cookies, or private reading data.
- Do not broaden the restricted expression evaluator into a general JavaScript or WebView execution environment without a separate threat model and review.

## Merge and release gate

- [ ] All repository/CI gate items are complete for the exact PR head.
- [ ] Device/provider gate is complete, or the PR owner explicitly accepts a documented, limited experimental release with the remaining risks visible.
- [ ] Release notes state that Legado support is experimental and list its limits.
- [ ] APK signing identity and checksum are verified against the intended release process.
- [ ] No temporary debug artifact is presented as a signed production release.
