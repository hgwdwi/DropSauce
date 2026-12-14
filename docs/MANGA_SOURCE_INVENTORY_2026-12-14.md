# Manga source inventory and compatibility plan

**Audit date:** 2026-12-14  
**Project:** DropSauce / Tsubaki Reader Next  
**Baseline:** `feat/native-copy-rela-manga-sources-20261213`

This inventory separates native adapters, user-imported Legado records, and Mihon extension repositories. A repository being listed is not the same as a source being runtime-verified.

## 1. Native manga adapters already present on this branch

| Source | Implementation | Current scope |
|---|---|---|
| 拷贝漫画 | `CopyApiNativeMangaSourceEngine` | Native API search, browse, detail, chapter, page and image flow |
| 热辣漫画 | Same native API engine, separate provider preset | Native API provider; not a separate Mihon extension in Copy20 |
| GoDa漫画 | `GoDaNativeMangaSourceEngine` | Native GoDa API and chapter-image decoding |
| 读漫屋 | `DumanwuNativeMangaSourceEngine` | Native POST search, detail, initial + `/morechapter` TOC, page parsing and source-owned image transport; JavaScript/WebView not used |
| 绅士漫画 | `ShenshiNativeMangaSourceEngine` | Native keyword/tag/category search, bounded pagination, synthetic collections, album detail and image flow; JavaScript/WebView not used; seeded disabled |

The GoDa native preset points at `baozimh.org` and its own API host. Do not assume it is identical to the separately packaged BaoziManhuaPlus extension in Copy20; the protocol and package identity must be audited independently.

## 2. User-provided Legado manga records

Audited from the user's historical `DropSauce_54_All_Import.json`. All three records were disabled in that import file.

| Original item | Name | Legado type / group | Rule characteristics | Status in this branch |
|---:|---|---|---|---|
| 22 | 🌈绅士漫画 | type 2 | Dynamic host discovery, JavaScript search/explore, generated request headers and custom image handling | Ported as `ShenshiNativeMangaSourceEngine` with bounded native Kotlin requests; seeded disabled. Unit tests exist, but real-site live acceptance is still pending. Historical PR #143 belongs to the older Kotatsu/Legado stack and is not a direct merge candidate. |
| 29 | 🌈读漫屋 | type 2 | POST search; chapter expansion uses JavaScript/WebView and a dynamic POST request | Ported as a bounded JavaScript-free native adapter in this branch; live-site acceptance remains pending. |
| 34 | 再漫画 | type 0, group 漫画 | API/JSON response plus JavaScript transformations for chapter and image lists | Not a native manga JSON source; needs an independent adapter or a reviewed conversion. |

The first two are Legado comic records, not ordinary CSS-only rules. 读漫屋 and 绅士漫画 now have explicit JavaScript-free native adapters, but their real-site acceptance must be tracked independently. The current native manga importer intentionally rejects Legado JSON rather than guessing a conversion.

**Redistribution note — 再漫画:** its embedded source comment references `jiwangyihao/source-j-legado` and includes additional conditions for republishing or modifying a complete source. Do not copy its full rule or port it as a derivative until the permission/notice requirements have been reviewed. An independently implemented adapter still needs a separate legal and protocol review.

The original custom mirror URLs in the private source pack are intentionally not reproduced in this public project document.

## 3. Mihon-compatible extension repositories

| Repository | Index URL | Signing key | Status |
|---|---|---|---|
| Keiyoushi | `https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.pb` | Pinned in `MangaCatalogManagement` | Already registered |
| Copy3000 / 热漫精选 | `https://raw.githubusercontent.com/aar0u/manga-extensions/repo/index.json` | Pinned in `MangaCatalogManagement` | Already registered |
| LittleSurvival / Copy20 | `https://raw.githubusercontent.com/LittleSurvival/copymanga-copy20/repo/repo.json` | `896d1ca35175c42baf61b1a157e4354df9568beed4ccc82a03762d1167005e79` | Registered by this change |

Copy20's current legacy index lists five Chinese extensions:

- CopyManga — 拷贝漫画; the upstream README says ReLa/热辣 can be selected by changing the API domain in extension settings.
- VomicMHPlus — vomic漫+
- BaoziManhuaPlus — 包子漫画+
- ManwaYuPlus — 漫蛙2+
- HipManga — 嬉皮漫画

The upstream index marks CopyManga, ManwaYuPlus and HipManga with `nsfw=1`; the catalog maps this to the existing 18+ warning label. Catalog discovery does not install or execute an extension. APK preparation remains gated by package/version/API/signing checks, and loading extension code requires a separate user confirmation.

## 4. Reference projects are not source repositories

- Kira was discussed as a third-party reader/reference client for Copy/ReLa, but no exact GitHub repository URL was present in the recovered conversation history. Do not invent an import URL.
- Copycopy was discussed as an implementation/reference project; the exact upstream repository URL was not recovered.
- Keiyoushi and Copy20 are actual extension repositories and can be consumed by the Mihon-compatible catalog client.

## 5. Novel-site references from the user's reading guide

These are novel sites, not manga sources, and remain a separate follow-up inventory:

- bilibili轻小说 — `https://www.bilinovel.com/`
- Novelia / 轻小说机翻机器人 — `https://n.novelia.cc/`
- Novalpie / 韩轻机翻 — `https://novalpie.cc/`
- ESJ Zone — `https://www.esjzone.cc/`
- 真白萌 — `https://masiro.me/`
- 轻之国度 — `https://www.lightnovel.fun/`
- 轻书架 — `https://www.lightnovel.app/`
- Z-Library — domain varies; do not pin a rotating mirror as a trusted source

## 6. Next verification sequence

1. Load the Copy20 repository index and confirm its five catalog entries and pinned signer.
2. Download and inspect one extension APK without installing it; verify package name, version, extension API and signing fingerprint.
3. Run a complete source flow only after explicit extension-load confirmation: search, detail, chapter list, image fetch, pagination and login state where required.
4. Complete Android 15 and Android 16 live acceptance for the newly ported 读漫屋 adapter.
5. Add a separate real-site acceptance case for the native 绅士漫画 adapter; its parser/unit coverage is not a substitute for live network verification.
6. Reconcile the historical 绅士漫画 adapter PR only as a reference; do not merge its older Kotatsu stack directly into DropSauce Next.
5. Keep 再漫画 blocked from code reuse until its extra redistribution/derivative conditions are reviewed.
