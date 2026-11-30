# RC7-G — candidate acceptance

Base: RC6 ceaa315a18fbc640651df361ced9301a29967e1d, CI run 46452830792 passed. RC6 physical-device acceptance remains outstanding. RC7 is an independent stacked branch/PR; no merge or public release is authorized by this document.

## Automated gates (pending until CI completes)

1. Checkout and verify exact candidate SHA.
2. Strict Chinese resource audit and online reader/shelf key and placeholder consistency.
3. Full JVM unit suite, including the 28 new RC7 test declarations across A–F, existing RC6/RC5 and inherited parser tests.
4. Strict Android Lint for githubPreview.
5. Assemble githubDebugAndroidTest (compilation only, not device execution).
6. Assemble shrink-enabled githubPreview and collect exactly one APK, COMMIT.txt and SHA256SUMS.txt.
7. Upload reports and preview artifact (14-day retention). CI failure blocks candidate acceptance.

Use the RC7 verification workflow, read-only permissions, exact-commit checkout. No real public novel sites are used in these automated tests.

## Manual device acceptance (not executed)

| Gate | Exercise | Required result |
|---|---|---|
| H01 | Install preview, launch, local comics/TXT/EPUB, locale switch | No startup regression; preserve RC6 data on compatible upgrade |
| H02 | Import synthetic CSS/default/XPath sources and use search/detail/TOC/body | Correct extraction, script rejection, same-origin rules |
| H03 | Import synthetic JSON API sources, comparison filters and reverse slices | Expected ordering; unsupported predicates fail closed |
| H04 | GET/POST next-page query, repeat/empty page, network failure then retry | Stable first-seen order, correct page/count, no speculative requests |
| H05 | Directory/body next links, cycles, oversize and cross-origin rejection | Bounded traversal and safe failure |
| H06 | Select 1–10 trusted sources; mixed successful/empty/error responses | Per-source status, no automatic disable/delete, results keep source identity |
| H07 | Cancel batch, dismiss/rotate, repeat search | No stale report overwrites, no extra source requests after cancellation where cooperative |
| H08 | Open a batch result, read and add to shelf | Correct source, original search seed, fingerprint guard, normal reader |
| H09 | Find alternate from shelf; title/author conflict, confirm/cancel | Only eligible candidates, original retained, new group inherited, no checkpoint/cookie/cache copying |
| H10 | Old checkpoint and existing alternate checkpoint; removed/changed source | Independent positions and no silent remapping or stale source opening |
| H11 | RC6 grouping/filter/search, RC5 reader typography, illustrations, cache and offline | Existing functions preserved |
| H12 | Small screen, large font, TalkBack, Chinese/English/Japanese | Usable controls and readable state labels |

## Known limits

The new static-rule syntax is a subset, not full Legado parity. Search stops on fully duplicated or empty pages and is capped at 20 pages/200 books. Batch probes only page one, up to ten selected sources and three simultaneous requests, with cooperative timeout; rule AJAX is disabled in batch. Health status is ephemeral and not a definitive source-failure verdict. Alternate suggestions require exact normalized title, optional matching author and explicit confirmation; no automatic progress migration. No trusted real-site corpus or Android runtime results were supplied; no compatibility percentage is claimed. Preview app ID and version metadata are unchanged from RC6, so an upgrade needs a compatible signing key; no uninstall or data reset is prescribed.

CI and manual gates must be reported independently. No claim of an APK download until the exact candidate artifact exists.
