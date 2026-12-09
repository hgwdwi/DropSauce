# 椿阅 Next（Tsubaki Reader Next）

A clean, independent Android reading app for novels and manga. This workspace is deliberately isolated from the legacy DropSauce app so both can coexist during migration.

## Non-destructive rollout

- Android application ID: `io.github.hgwdwi.tsubakireader.next`
- Current preview: `0.2.2` (versionCode `4`)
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
- Imported sources start disabled. Novel sources require a successful content read; native manga sources require a successfully downloaded and decoded image before enabling.
- Mihon/Keiyoushi extension APK loading and repository catalogs are not yet integrated into this preview; they remain the next manga-engine milestone.
- Local EPUB/TXT novels and CBZ/CBR/PDF/image comics are part of the product roadmap.
- No TTS feature is included in this reader project.

See [PRODUCT_SPEC.md](docs/PRODUCT_SPEC.md), [ARCHITECTURE.md](docs/ARCHITECTURE.md), and [COMPATIBILITY.md](docs/COMPATIBILITY.md).
