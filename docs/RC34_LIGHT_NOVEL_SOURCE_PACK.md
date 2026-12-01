# RC34 source integration

## Input inventory and installation

The three user exports are byte-identical (54 records, SHA-256
ac5da2722098029a651fd23ac110f6751700914c1cb9bf1fa251f55b4e90de32).
The later Wikisource V2 record supersedes the earlier record at the same URL.
Together they represent 55 unique source URLs. This is an inventory count, not a live compatibility count.

Public builds do not contain third-party user exports. The earlier candidate included
a raw export; it has been removed from the branch tip because individual source
notices restrict redistribution. The historical commit is not rewritten here.
Do not publish or redistribute that earlier candidate. Review rights separately.

Use the source manager's multi-document picker to select the original export and
Wikisource V2, review the entries, and save all. Duplicate URLs within the import
are skipped; existing entries at matching URLs are replaced by explicit import.
Unsupported sources are saved disabled, never executed. Existing supported sources
not in the selected import are retained. A personal build can also place an
authorized source pack in the ignored local asset path
app/src/main/assets/legado/novel-source-pack.json. On first opening the manager it
is merged once without replacing existing entries; the public app must work when
the asset is absent. No network calls occur in this import.

## Source families

The supplied JSON contains rule records for Wenku8, BiliNovel, ESJ, Masiro,
LightNovel.fun, Novelia-related machine translation, Ciweimao, SF and other sites.
Rules may be stale, require authentication, or contain unsupported JavaScript.
No live compatibility or rights to hosted works are established by import.
Other website shortcuts are browser-only, not functioning adapters.

Novel sources, user-selected manga extension repositories, and external clients
are distinct mechanisms. Kira, Yomiru, LNReader and LightNovelShelf Flutter are
reference implementations, not importable Legado source packs. Review their
licenses and supported protocols before any code reuse. Keep the existing
Keiyoushi extension index support separate; neither install nor execute extensions
automatically. Honor authentication, site terms, and content authorization.

## Acceptance

Test import with user-provided local input, exact duplicate handling, disabled
unsupported sources, persistence across restart, and search/TOC/content only for
authorized compatible sources. Build and inspect the public preview without
personal data, then test on device. CI and device acceptance are pending.
