# RC2 automated regression and preview build gate

Verified source: d228744ffa7c69f402287f3798402d307e96c25d
CI: https://github.com/hgwdwi/DropSauce/actions/runs/46352855484

Parsed JUnit XML artifact 15346868051: 71 suites; 342 tests; 0 failures, 0 errors, 0 skipped.
Parsed Android Lint XML artifact 15346664788: 0 issues.

Representative existing coverage: local shelf classification (10), shelf filtering (5), content scan (6), CBZ filtering (2), single import regression (2), TXT conversion (17) and fixture regression (3), EPUB parser (2), EPUB chapter links (6), EPUB link resolver (4), PDF outline (2), reader black-screen regression (4), reading progress (9), chapter pages (7), novel extension compatibility (6), Legado HTTP reader integration (8). These are JVM tests including source-contract checks; no claim of instrumentation or physical-device pass.

RC2 build: use isolated build/rc2-preview, with existing Preview Build workflow's unit-test, strict lint and assembleGithubPreview gates. Keep existing versionName 1.2.0 / versionCode 84, preview application ID io.github.hgwdwi.tsubakireader.preview; RC2 identifies the candidate by commit SHA. No public release, no merge, no change to Draft PR #4. The existing workflow may use a runner-local debug signing key if release signing is not configured; in-place updates from RC1 are not guaranteed. Verify APK signing and checksum before installation. Use disposable library copies and follow COMIC_NOVEL_LIBRARY_ACCEPTANCE.md, including WebView renderer loss, manual retry, restored position and asynchronous cookie timing. Device validation is still pending.
