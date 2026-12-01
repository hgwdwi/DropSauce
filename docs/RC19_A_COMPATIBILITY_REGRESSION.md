# RC19-A — compatibility boundaries and full regression plan

Base: RC18 422d58c227c6454454e84a8de39a089d3b6c3558. New branch feat/rc19-regression. At preflight RC16 and RC17 passed JVM and strict lint; RC17 instrumentation compilation also passed and preview packaging started. RC18 run 46565252429 was preparing dependencies. No new artifact confirmed.

## Source-verified storage boundaries

| Store | Verified boundary | Upgrade / recovery risk |
|---|---|---|
| Native Room kotatsu-db | MangaDatabase version 40, 19 entities, migration registrations 1→2 through 39→40, no destructive fallback in builder | Need actual migration fixture; 39→40 drops sync_ triggers for recreation, not entity data |
| Online shelf | filesDir/legado/online-shelf-v1.json, schema 1, optional labels | Old strict parser may reject nonempty labels; do not promise downgrade |
| Online bookmarks | filesDir/legado/online-bookmarks-v1.json, schema 1, 100 per book / 1000 total | Exact book/source fingerprint identity and bounded restore |
| Online progress | SharedPreferences legado_online_novel_progress_v1, hash keys, 100 records | Existing record wins on restore; no eviction during restore |
| Online source registry | filesDir/legado/legado-sources.json | Explicit reviewed sources only; fingerprint changes invalidate old entries |
| Cookies | per-source private cookie JSON, bounded | Not included in portable online backup |
| Online chapter cache | cacheDir/legado-online-v1; 64 MiB/512 files default | Disposable, not authoritative; eviction must preserve durable records |
| Online reader preferences | SharedPreferences legado_online_reader_settings | Existing keys and enum values unchanged |
| Reading statistics | Separate native/anonymous stores described by RC15 acceptance; no-backup boundary | Actual device persistence, privacy and clear-race tests pending |
| Portable online backup | RC14 subset; exact registered source required; existing records win; no labels | No whole-restore rollback; unsafe URL omissions, retry and partial recovery need tests |

App version from app/build.gradle: 1.2.0 (84), production applicationId io.github.hgwdwi.tsubakireader, Preview suffix .preview. Preview may use release or debug signing depending on available configuration. Verify actual signing certificate, package and installed version before upgrade; don't uninstall the original app to force installation. Equal versionCode does not itself prove installation compatibility. Test only disposable fixtures/profile.

The Room schema export at the guessed app/schemas/.../40.json path was not found; actual schema export location or availability remains unverified. No claim of historical schema compatibility based solely on migration registrations. RC19-B must locate authoritative schema fixtures or explicitly document limitations and build targeted migration tests.

## Acceptance matrix

qa/rc19_acceptance_matrix.json defines 40 cases: 31 P0, 9 P1; 23 device, 3 instrumentation, 8 JVM, 1 static, 3 manual, 2 CI. All start NOT_RUN. scripts/audit_rc19_acceptance.py validates the plan and evidence structure; --require-p0 is a separate promotion gate, not a reason to prevent development preview builds. PASS needs evidence matching the declared method and exact candidate SHA. Structural verification cannot authenticate the evidence content; reviewers must inspect it. No compile-only substitution for actual device/instrumentation execution.

B migration and upgrade; C backup/recovery; D functional regression; E privacy/security/stability; F exact-SHA CI and evidence collection. No schema bump, production change, release, main merge, or actual device tests in A. RC19 scope is bounded to integrated features and risk-based regression, not every upstream feature.
