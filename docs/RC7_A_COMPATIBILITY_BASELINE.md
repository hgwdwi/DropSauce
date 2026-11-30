# RC7-A — Compatibility baseline and expansion gates

Frozen RC6 baseline: ceaa315a18fbc640651df361ced9301a29967e1d.
RC6 CI run 46452830792 passed; physical-device acceptance is not established.
This inventory describes the repository at that SHA, not upstream Legado parity.

## Existing support (do not reimplement)

| Family | Existing implementation | Remaining gaps / limits |
|---|---|---|
| CSS | Explicit @css, default selectors, extraction, fallback/concat/interleave | Broader default indexing grammar and CSS edge cases need fixtures |
| XPath | @xpath, //, .//, node selection and limited terminal attribute/text extraction via jsoup | Scalar XPath functions, relative forms and text-node semantics need validation |
| JSONPath | Root, named properties, quoted properties, wildcard, indices, unions, positive slices, recursive names | Predicate filters, property unions, negative strides not implemented |
| Dynamic rules | Interpolation, @put/@get, restricted Rhino scalar AST, java.get/put/ajax | No arbitrary scripts, loops, jsLib, login or native bridge expansion |
| Regex | RE2J bounded literal replacement | No group replacement, lookaround or backreferences |
| Search | GET/form POST, key/page and restricted page arithmetic, charset/header allowlist | UI requests page 1 only; no aggregate search |
| Directory/content | Explicit nextTocUrl (20 pages), nextContentUrl (10 pages), cycle/aggregate limits; reverse chapter list | Next-page semantics and ordering require regression fixtures |
| Metadata | Title, author, introduction, kind, last chapter, word count, same-origin cover URL; separate tocUrl | Optional extraction validation only inspects first branch; broader grammar needs field-aware tests |
| Network | Same-origin links/redirects/ajax, isolated cookies, bounded response/timeouts | No arbitrary headers, cross-origin request relaxation, login bypass |
| Storage/UI | Online reader/cache/shelf, progress, local-library entry | Source health, aggregate search, replacement are not implemented |

## Concrete audit findings

1. Previous docs/LEGADO_COMPATIBILITY.md predates RC5/RC6; its claim that there is no full online reader is stale.
2. LegadoStaticRule.extraction reports the first branch only; optional-rule preflight cannot use it to certify every composite branch. Review this with field-aware fixtures before changing acceptance.
3. LegadoHttpReader already accepts page argument, while LegadoSourcesDialog.search calls it without page. Distinguish explicit user paging from directory pagination.
4. Search and TOC use URL deduplication; source-local transient book variables prevent durable favorites. Do not silently remove that shelf constraint.
5. JSONPath has per-result and recursive traversal bounds. Review aggregate work across recursive steps/nodes before widening grammar.
6. Fetch helpers currently constrain origin, but the inherited network-security config trusts user CAs and allows cleartext. Same-origin is not a general sandbox or assurance that a host is public. Do not silently widen network privileges.

## Test inventory (source inspection, not RC7 execution)

- LegadoStaticRuleTest: 11 test declarations.
- LegadoSourcePreflightTest: 8.
- LegadoHttpReaderIntegrationTest: 17.
- LegadoPaginationTest: 4.
- LegadoRequestRuleTest: 5.
- LegadoPureExpressionTest: 7.
- LegadoDynamicRuleTest: 3.
- Other existing tests cover cookies, source store, redirects, CSS reader and offline reader.

Use synthetic HTML/JSON and local MockWebServer by default. Source import, preflight and static query tests must perform no external requests. Real sources require user-provided authorized fixtures, explicit network activation and separate recorded compatibility measurements. No compatibility percentage is claimed without a denominator and results.

## Sequence

- A: source inventory, fixture baseline, no runtime changes.
- B: field-aware static-rule validation and targeted CSS/default/XPath improvements; preserve existing accepted fixtures.
- C: bounded JSONPath extensions and aggregate work limits.
- D: explicit search paging and pagination regression; never infer next URLs for TOC/content.
- E: user-triggered source health and bounded aggregate search, with isolated per-source failures and cancellation.
- F: source replacement design with explicit confirmation; do not silently remap reading position or copy credentials.
- G: exact-commit CI, APK, device acceptance and approved-source compatibility evaluation.

Each change requires positive and negative synthetic regression cases, no arbitrary JS or WebView, unchanged same-origin policy, and no mutation of RC6/main. No real site testing was performed in this audit.
