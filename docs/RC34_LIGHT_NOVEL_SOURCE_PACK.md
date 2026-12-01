# RC34 light-novel source pack

## Packaged user-provided rules

The first-run source pack is `app/src/main/assets/legado/novel-source-pack.json`.

- `shareBookSource.json`, `shareBookSource(1).json`, and `shareBookSource(2).json` were byte-identical (SHA-256 `ac5da2722098029a651fd23ac110f6751700914c1cb9bf1fa251f55b4e90de32`). They are included once, not three times.
- The two RC3 Wikisource files target the same origin. The V2 file is retained because its comment and directory selector describe the later multi-chapter variant; the older single-page test variant is not duplicated.
- Result: **55 unique source records** from the supplied files. The pack retains original names, URLs, comments, groups, and rule JSON.

When the Legado source manager is opened for the first time after this version, the app merges the pack into the private source registry. Existing user-edited entries win; the seed marker prevents repeated imports. No source is fetched during seeding.

## Compatibility and execution boundary

The current reader implements a restricted, script-free Legado subset. The pack is inspected locally before storage:

- Compatible static sources remain searchable.
- Sources with unsupported JavaScript, login scripts, unsupported request features, invalid URLs, or non-text source types are preserved but disabled.
- The two manga-type entries in the mixed pack are not executed by the novel source reader.
- Original JS, login fields, and discovery rules remain data for export/review only. The importer does not evaluate them.

This is intentional: importing a source record is not proof that its search, table-of-contents, or chapter-content rules work against the live site. Site availability, login requirements, anti-bot checks, and regional access still require separate verification.

## Site coverage

The supplied JSON already contains rule records for several sites named in the reading guide, including Wenku8, BiliNovel, ESJZone, Masiro, LightNovel.fun, and other Japanese/Korean/Chinese novel sources. Whether each one is executable is shown by the in-app Ready / Unsupported / Disabled status, not inferred from its presence in the JSON.

The app also exposes browser shortcuts for the following additional or account-dependent sites:

- Novelia — `https://n.novelia.cc/`
- Novalpie — `https://novalpie.cc/`
- LightNovelShelf / 轻书架 — `https://www.lightnovel.app/`
- Z-Library — `https://zh.z-library.sk/`
- Ciweimao / 刺猬猫 — `https://www.ciweimao.com/`
- SFACG / 菠萝包 — `https://book.sfacg.com/`
- Fanqie / 番茄小说 — `https://fanqienovel.com/`
- Baidu Tieba — `https://tieba.baidu.com/`

These shortcuts open the website in the browser; they are not falsely presented as executable Legado sources. Novelia exposes a custom JSON API and needs a native API adapter. Novalpie's referenced source patterns require authenticated browser/WebView handling. LightNovelShelf uses its own app/service protocol. Those are separate adapter projects, not safe static-rule imports.

## Client and plugin references

These are reader applications or plugin ecosystems, not book-source JSON files:

- [LNReader](https://github.com/LNReader/lnreader) and its [official plugin catalogue](https://www.lnreader.app/plugins). LNReader plugins use a separate plugin/repository format; arbitrary plugin code is not imported or executed by DropSauce.
- [Yomiru](https://github.com/hesitation-snow/Yomiru), a third-party Flutter client for 轻之国度.
- [LightNovelShelf Flutter](https://github.com/LightNovelShelf/Flutter), the official 轻书架 Flutter client.
- [Kira](https://github.com/caolib/kira), a third-party 拷贝漫画 / 热辣漫画 client that also supports light novels.

No code from these clients is copied into this pack. They are references for future protocol and UX research only.

## Attribution and redistribution

All per-source comments and attribution fields from the user-provided JSON are preserved. The identifiable [ZWolken Light-Novel-Yuedu-Source repository](https://github.com/ZWolken/Light-Novel-Yuedu-Source) declares MIT; individual entries may identify other authors or origins. A source URL does not grant rights to the novels, translations, covers, or other hosted content. Before publishing a release that redistributes the whole pack, retain the source comments and review the applicable per-source notices and permissions.
