# RC7-C — bounded JSONPath expansion

Implemented in LegadoJsonPath.kt; source preflight and extraction both use this parser.

| Feature | Example |
|---|---|
| Typed equality / inequality | $.books[?(@.active == true)] |
| Nested relative property | $.books[?(@.meta.kind == 'novel')] |
| Numeric comparison | $.books[?(@.score >= 10)] |
| Property union | $['title','author'] |
| Negative stride | $.books[::-1] |
| Index range with negative stride | $.books[-2:0:-1] |

Filters select array elements by a fixed relative property path (1–8 identifier segments) and a single scalar literal. Supported operators are ==, !=, <, <=, >, >=. Ordered comparisons are numeric only. Numbers are compared as BigDecimal without string/boolean coercion. Missing properties never match, including !=; explicit null is distinct from missing. String comparisons are case-sensitive. Quoted names/literals support escaping the matching quote or backslash only; this is not full RFC 9535 compatibility.

Property unions preserve requested order, skip missing/null values and support quoted commas/brackets. Reverse slices distinguish omitted end from explicit -1. Existing positive slices and numeric index unions remain supported.

Limits per JSONPath selection: path <= 512 characters, <= 32 steps, <= 10,000 results per step, <= 100 union items, absolute stride <= 10,000 and nonzero, literal <= 128 characters, aggregate budget <= 100,000 charged operations across all steps/nodes (including attempted result additions), recursive iterator stack <= 256. The aggregate budget is per selection, not a source-wide CPU/time budget.

No existence-only predicates, compound boolean conditions, regex predicates, computed keys, arbitrary scripts or function calls. No network policy changes. The seven new synthetic tests cover typed comparison, nested properties, unions, reverse slices, rejection, aggregate work and preflight integration. They are source additions only until the RC7 CI run executes them.
