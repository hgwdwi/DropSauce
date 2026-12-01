# RC36 public-source catalog

Audit date: 2026-12-02. Index metadata only; no third-party extension execution, chapter scraping, or content redistribution.

## Enabled by explicit user action

- Keiyoushi (Mihon): RC35 preset; protobuf with legacy URL migration.
- LNReader community-maintained official project index: RC35 preset; JSON/JS.
- NovelSourcery (Tsundoku): RC36 preset. Its repo.json explicitly points to https://github.com/NovelSourcery/extensions/raw/repo/index.pb. The app reuses novel APK classification, signature checks and install confirmation. End-to-end compatibility not established.
- Official novel browser shortcuts: Syosetu, Kakuyomu, Novelup+, Aozora Bunko, Project Gutenberg. No automated chapter extraction.

## Additional community catalog audit

| Project | Entries | IDs overlapping LNReader official | Additional IDs |
| --- | ---: | ---: | ---: |
| LNReader official | 374 | 374 | 0 |
| chunchuncrimson/my-lnreader-plugins | 252 | 245 | 7 |
| BananaCounty/lnr-plugins | 4 | 1 | 3 |

Total 630 entries; 384 unique plugin IDs. All listed plugin code URLs use HTTPS; this does not establish code trust or site authorization. Official index declares 8 Chinese and 2 Japanese entries. Do not automatically install or merge community indexes: equal plugin IDs can represent different builds. Review repository provenance, plugin code, and conflict handling first.

Legado source packs (including ZWolken/Light-Novel-Yuedu-Source) remain manual import candidates, not bundled or validated sources. Do not conflate Legado rule arrays with executable extension manifests.

## Candidate official manga browser links

MANGA Plus (https://mangaplus.shueisha.co.jp/), Kadocomi (https://comic-walker.com/), pixiv Comic (https://comic.pixiv.net/), Shonen Jump+ (https://shonenjumpplus.com/), WEBTOON (https://www.webtoons.com/). These are candidates, not integrated adapters. Respect service terms, licensing, access restrictions and region availability.

## Acceptance gates

- Legacy and current known index URLs resolve to the same canonical identity.
- Existing unknown URLs are not rewritten.
- Empty known catalogs are not reported as healthy.
- Novel APK classification remains distinct from LNReader JS.
- Execute offline tests and Android build; validate catalog refresh and installation separately on device with authorized content.
- No automatic installation; no third-party payloads or personal source exports bundled.
