# RC6-F — Online shelf acceptance

RC5 baseline: 425865357eecb73b596dbaf9d3525aaf7cb5397b. RC5 CI run 46443654725 succeeded; device acceptance is still required. RC6 must remain a separate candidate; do not merge or publish before acceptance.

## Scope and limits
- Explicit durable favorites, up to 200 entries and 2 MiB registry; single optional group, max 40 characters; old v1 entries without group load normally.
- Source fingerprint checked on shelf reopening and reader initialization; missing/disabled/changed sources cannot launch. No rule variables, cookies, headers or chapter bodies are stored in the shelf. Books requiring transient search variables are excluded. URLs are private but may contain sensitive queries.
- Main local-library header opens independent online shelf; does not change local filters/index/selection/import. No unified mixed book grid.
- Search title/author/source/group; combined group and checkpoint/source-status filters; recent/added/title/author sorts with deterministic tie breaking. No phonetic CJK sorting. Filters survive recreation but are not permanently saved.
- Checkpoint is a saved position, not evidence a chapter was completed. The existing progress store retains at most 100 books; favorites may outlive checkpoint eviction. Cached directory metadata is last-known, not a live chapter count. Cache limit and online reader safety restrictions remain RC5 behavior. No whole-book download or new TTS.
- Removing a shelf item does not delete its progress, cache or local imported files.

## CI gates
Exact candidate head checkout, strict zh-CN audit, online resource consistency audit, complete JVM tests, strict Android Lint, instrumentation compilation, shrink-enabled GithubPreview APK, exactly one artifact plus SHA256SUMS.txt and COMMIT.txt. Reports retained 14 days. The RC6-specific workflow is read-only and guarded to the expected same-repository PR or owner branch.

Run locally with JDK17 and Android SDK API37, NDK 28.2.13676358, CMake 3.31.6, exact candidate checkout:
```powershell
git submodule update --init --depth 1 app/src/main/cpp/libjxl
git -C app/src/main/cpp/libjxl submodule update --init --depth 1 third_party/highway third_party/brotli third_party/skcms
python scripts/audit_zh_localization.py --strict-resources --out build/zh-audit.json
python scripts/audit_rc5_reader.py
.\gradlew.bat :app:testGithubDebugUnitTest :app:lintGithubPreview :app:assembleGithubDebugAndroidTest :app:assembleGithubPreview --stacktrace --console=plain
```
Check exit status. Instrumentation compilation is not execution. Run connected instrumentation separately on a device and test the shrink-enabled preview manually. Do not treat local SDK installation failure as app-code failure.

## Manual device gates (all NOT RUN at authoring)
- G01: install RC6 preview alongside normal app, navigate local All/Comics/Novels; import/search/delete regression.
- G02: supported search result, add/remove, duplicate save, close/reopen/process restart; refresh updated source keeps group.
- G03: temporary-variable book not eligible; malformed shelf fails without silent overwrite.
- G04: missing/disabled/changed source is retained but cannot be opened; re-add from current source; verify no request for invalid source.
- G05: open saved novel from local library without searching; resume previous position; return refresh updates checkpoint and recent ordering.
- G06: directory cleared or chapter removed/reordered; no false chapter count; checkpoint fallback.
- G07: group edit/clear/restart, query, status and group combination, all sort orders and filtered pagination.
- G08: rotate with active filters, rapid taps, background/restore, large fonts, landscape, TalkBack and three locales.
- G09: source/cookie/cache clear and favorite removal; verify local data and unrelated sources remain intact.
- G10: RC5 full text/image/offline/prefetch/navigation/settings regressions; limits and memory behavior.

Record candidate SHA, device/OS and PASS/FAIL/BLOCKED/NOT RUN for each. Before promotion, verify APK checksum, exact commit and device gates; no main merge/tag/release from this stage.
