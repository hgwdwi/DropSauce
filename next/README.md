# 椿阅 Next（Tsubaki Reader Next）

A clean, independent Android reading app for novels and manga. This workspace is deliberately isolated from the legacy DropSauce app so both can coexist during migration.

## Non-destructive rollout

- Android application ID: `io.github.hgwdwi.tsubakireader.next`
- Current preview: `0.2.4` (versionCode `6`)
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
