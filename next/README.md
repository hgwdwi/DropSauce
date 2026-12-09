# 椿阅 Next（Tsubaki Reader Next）

A clean, independent Android reading app for novels and manga. This workspace is deliberately isolated from the legacy DropSauce app so both can coexist during migration.

## Non-destructive rollout

- Android application ID: `io.github.hgwdwi.tsubakireader.next`
- Current preview: `0.2.5` (versionCode `7`)
- Legacy Preview package remains untouched: `io.github.hgwdwi.tsubakireader.preview`
- No uninstall, clear-data, or in-place replacement of the legacy app is part of development or acceptance.
- Personal source packs, credentials, cookies, and user databases are never committed to this repository.

## Build

From the repository root:

```powershell
./gradlew -p next :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

APK output:

`next/app/build/outputs/apk/debug/app-debug.apk`

## Product boundaries

- Separate novel and manga source engines; manga is never routed through the Legado parser.
- Legado JSON source import/export retains original fields and unknown rule data.
- Native manga JSON/CSS v1 import/export is separate from Legado; the preview supports GET + CSS search, detail, chapter and image URL parsing, plus first-image download/decode verification.
- Mihon/Keiyoushi catalog discovery, signed APK verification, explicit second-stage execution consent, app-private extension loading, and a separate Mihon `CatalogueSource` manga adapter are integrated.
- Mihon manga sources support search, detail, chapter, page-list and image download through `HttpSource`; image responses are bounded and raster-signature checked before Android decode. Novel extensions and non-`HttpSource` image transports are not enabled in this preview.
- Imported sources start disabled. Novel sources require a successful content read; native and Mihon manga sources require a successfully downloaded and decoded image before enabling.
- Loading an extension executes third-party code inside the app process. APK package, version, extension API, repository signing fingerprint and SHA-256 are checked; the user must confirm execution separately from download.
- Local EPUB/TXT novels and CBZ/CBR/PDF/image comics are part of the product roadmap.
- No TTS feature is included in this reader project.

See [PRODUCT_SPEC.md](docs/PRODUCT_SPEC.md), [ARCHITECTURE.md](docs/ARCHITECTURE.md), and [COMPATIBILITY.md](docs/COMPATIBILITY.md).

## Mihon source persistence

- Existing source records are reconciled transactionally without deleting historical rows or changing the Room schema. Unchanged verified APKs retain their state; changed bytes, new versions and unavailable sources cannot inherit verification.
- The previous private APK is retained until its replacement loads successfully. Failed upgrades restore it; interrupted upgrades with a retained backup are restored before the next startup scan.
- CI covers reconciliation fixtures. Actual extension loading and Android device lifecycle still require separate acceptance.

## Android manga acceptance (v0.2.5)
- CI unit/lint/APK and Android instrumentation compilation are separate from emulator acceptance.
- The device fixture uses synthetic HTML/images and checks three distinct decoded pages and invalid raster rejection. It is not a live website test.
- Live network acceptance reads Keiyoushi's actual index and decodes three consecutive pages from David Revoy's open-license Pepper&Carrot episode 1 (CC BY 4.0, https://www.peppercarrot.com/en/webcomic/ep01_Potion-of-Flight.html). It starts at a known chapter, and is not a live search or Mihon APK execution test.
- The explicit opt-in MihonLiveExtensionTest executes a single independently approved APK, restricted to a clean Android emulator, verifies package, repository signer and SHA-256, then exercises keyword search, exact title, exact authorized chapter, three images and source reload. It is not executed by automatic CI; supply the approved arguments on a disposable emulator.

Example (replace values with a trusted extension and authorized content, not credentials):
```powershell
./gradlew -p next :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=io.github.hgwdwi.tsubakireader.next.MihonLiveExtensionTest -Pandroid.testInstrumentationRunnerArguments.liveExtension=true -Pandroid.testInstrumentationRunnerArguments.extensionPackage=PACKAGE -Pandroid.testInstrumentationRunnerArguments.extensionSha256=APPROVED_SHA256 -Pandroid.testInstrumentationRunnerArguments.sourceName=SOURCE -Pandroid.testInstrumentationRunnerArguments.keyword=QUERY -Pandroid.testInstrumentationRunnerArguments.expectedTitle=TITLE -Pandroid.testInstrumentationRunnerArguments.chapterTitle=CHAPTER
```

Fixture PASS, live index PASS, real raster PASS, and real extension PASS must be reported separately. Actual physical-device acceptance remains independent. No automatic third-party APK execution on CI or end-user devices.

## v0.2.6 source management
- Built-in Keiyoushi index and pinned repository signing fingerprint; a signer change needs explicit investigation, not automatic trust.
- Manga-only catalog filtering by language, installed status, update availability, name and package.
- Installed extensions remain manageable without downloading the catalog. Removal is serialized with runtime operations and reconciles historical source records.
- Native manga JSON source creation/editing uses the existing importer. Unchanged identity preserves state; changed rules create a new disabled record transactionally and retire the old record. Duplicate or stale edits are rejected. File import/export remains independent of Legado.
- No third-party APK is preinstalled or automatically executed. Individual sites still require real acceptance; catalog presence is not compatibility evidence.

## v0.2.7 per-source acceptance
- The manga page offers an explicit keyword, exact title and exact chapter acceptance workflow. Only an unambiguous match, detail, chapter, consecutive page references and three distinct decodable raster images pass. A short chapter is not accepted as a three-page test.
- Room schema 3 retains the latest report per source revision, including stage, sanitized failure code, counts, image dimensions, SHA-256 and timestamp. APK changes and unload invalidate evidence. Failed acceptance disables the source.
- Prior single-image verification is migrated to LEGACY_PREVIEW_ONLY and disabled until a new full acceptance. First image preview no longer enables sources. Novel verification is unchanged.
- JVM tests use injected image probes and fixtures; real image decoding is independently tested on Android. No real third-party site is declared compatible from fixtures or catalog metadata.

## v0.3.0 reader
- Full-screen manga view: vertical lazy list and horizontal pager with LTR/RTL layouts, page jump, previous/next page, 1–3x zoom and pan in horizontal mode.
- Chapter switching follows the source's displayed chapter list order, not guessed chronological chapter numbers.
- App-private encoded cache is bounded to 128 MiB, keyed by source, revision, chapter and image. Invalid cache data is discarded; page retry forces a network refresh. Prefetch is limited to the next two logical pages.
- Per-chapter last page and reading mode persist locally. Source acceptance remains separate; ordinary reading does not automatically mark a source verified. Existing decoder downsampling remains in effect.
- Device instrumentation covers cache hits, retry, revision isolation and progress restore. Gesture UX, actual websites and physical-device acceptance remain separate.

## v0.4.0 unified library
Room schema 4 adds source-scoped novel/manga work identities, favorite, category, latest chapter/page, latest read time and directory fingerprints. Migration adds a table and index only. Reading records a recent work; favorites preserve category and progress. Resume reloads the original detail and chapter by exact URL; a missing source/chapter is not silently substituted. Manga resumes at its saved page; novels resume at chapter start. Manual directory checking detects a change in the set of chapter URLs, not a verified count of newly published chapters. Full backup/import and automatic updates remain separate work. Android tests exercise DAO transactions and out-of-order progress, with physical-device and schema migration acceptance still pending.

## v0.5.0 source catalog and full backup
- Built-in source discovery entries point to upstream community repositories; no third-party source rules are copied into app assets. Remote imports are HTTPS-only, redirect-bounded, 8 MiB bounded, exact-name filtered, and use the existing importer. Every imported source remains disabled and unverified. JavaScript, XPath, JSONPath and POST are not executed by the current Legado GET+CSS engine; catalog notes expose these limits.
- Mihon presets include Keiyoushi and the aar0u Copy3000/Hot Manga community fork. Each preset pins its own repository signing fingerprint before APK preparation; custom repositories still need a valid signing fingerprint and APK signature match.
- Full JSON backup v1 includes Legado, pending-review and native manga source definitions, library/favorites/categories/progress, and manga reading mode. A SHA-256 checksum and strict schema/size/count validation run before database writes.
- Restore is merge-only and idempotent: existing records are not overwritten. Restored sources are disabled, acceptance evidence is discarded, and they must be re-tested. Mihon APK binaries, extension private runtime data, image cache and app-private files are not included; reinstall extensions from their repository after restore.
- Backup tests cover round-trip, checksum tampering, source trust reset and database duplicate merge. No source is silently enabled.

## v0.6.0 safe Legado GET/POST + JSONPath subset
- Adds native static GET/POST search templates. The URL and form/JSON body may use {{key}}, {{page}} and {{baseUrl}}; JavaScript-built request bodies remain unsupported.
- Supports an explicit request charset such as GBK for URL encoding, request body encoding and response decoding. The declared charset is also applied to detail, TOC and chapter-content GET responses.
- Adds a non-executable JSONPath subset for JSON responses: property paths, array wildcards, numeric/negative indexes, property unions and recursive descent. JSON values may be interpolated into URLs with {{$.field}}.
- The compatibility audit distinguishes CSS/GET candidates, JSONPath/static-POST candidates and sources requiring advanced JavaScript/XPath/browser behavior. These are compatibility classifications, not network verification.
- Adds regression tests for POST form encoding, GBK, JSON search extraction, JSONPath union/index/recursive selection and URL interpolation. Response bodies are bounded to 8 MiB.
- This does not implement JavaScript, XPath, login, CookieJar/session persistence, anti-bot challenges, browser rendering, JSONPath filters, payment/VIP flows or site-specific API signatures. Wenku8/LK/ESJ/BiliNovel/Masiro are not promoted to fully usable sources merely because parts of their rules can now be parsed.

## v0.6.1 source-pipeline hardening and upstream catalog acceptance
- Corrects newline joining, charset propagation to content pages, relative/query-only URL resolution against the response URL, and contiguous chapter ordering.
- Static POST without a body fails with a typed unsupported-rule error. Novel response bodies are read with a streaming byte limit, including unknown-length responses.
- JSON rules reject unsupported executable/filter/slice syntax and missing/ambiguous template values. Selection count, path length and recursion are bounded. These limits are not a complete sandbox for arbitrary regex rules.
- Compatibility diagnostics retain supported features even when a source also needs unsupported capabilities.
- Adds deterministic regression fixtures for complete JSON search/detail/TOC/content, GBK propagation, pagination and streaming limits. Adds an Android real-network catalog audit that downloads the five upstream source packs, imports one exact source per preset, verifies duplicate-import idempotence and refuses unverified activation. SHA-256 evidence identifies downloaded bytes. This is source-pack import acceptance, not a live novel-reading test.
- Login/session persistence, site-specific adapters, XPath and actual target-site reading remain separate. No access restrictions are bypassed.


## GoDa extension APK static preflight
- CI reads the live Keiyoushi `repo.json` and `index.json`, selects only package `eu.kanade.tachiyomi.extension.zh.baozimhorg`, and downloads its catalog-listed APK over HTTPS.
- The preflight verifies repository fingerprint consistency, APK signer certificate SHA-256, package name, version code and version name, then records the APK SHA-256.
- This job does not install or execute third-party code. Its artifact is static-integrity evidence only; it is not a malware-safety certification or a live website compatibility result.
- The separate `MihonLiveExtensionTest` still requires an explicit approved APK SHA-256 and a disposable Android emulator before executing the extension.
