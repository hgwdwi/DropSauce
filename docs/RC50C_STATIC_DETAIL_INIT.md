# RC50-C static detail initialization

Implements the exact bounded HTML selector subset `id.<identifier>` for ruleBookInfo.init. Preflight and runtime share the same parser. Detail metadata and TOC links are evaluated against the uniquely selected container; a missing, ambiguous or non-HTML root fails without falling back to unrelated content. No source JS is run, and same-origin URL checks remain unchanged.

Private export structural projection (55 entries): six simple init fields now have recognized syntax. Known blocked lower bound decreases from 46 to 40; not-yet-excluded upper bound rises from 9 to 15 (13 originally enabled). This projection is not a production preflight or live reading measurement. Actual HTML must contain the expected container and all downstream selectors must work.

Other init forms (including data and script expressions), canReName, ruleContent.title and unrecognized numeric image-style hints remain blocked. Their semantics require separate implementation and verification. No source rules, source content or credentials are published.

Regression coverage: correct detail scope and TOC, missing and duplicate containers, invalid init syntax/types, same-origin restrictions, fixture search-to-content parsing. Full Android CI required; physical and website acceptance pending.
