# RC50-G static login-link compatibility

Recognize a bounded literal same-origin login URL or root-relative login path, without implementing or invoking authentication. Reject root paths, query/fragment-bearing links, encoded/ambiguous paths, foreign origins, nonliteral values and dynamic scripts. Preserve the original login field and mark authentication inactive in preflight. Ordinary user-triggered reading requests remain subject to all existing origin, request, cookie and server authorization restrictions. For recognized login links, stop before requesting the exact declared path (including trailing slash/query variants) and report HTTP 401/403 as access denied. No automatic login, credential submission or access-control bypass. This is not a universal login-page detector: an unrelated login path or HTTP 200 login document may still need source-specific diagnostics. Existing cookies are not changed. Other authentication fields remain blocked.

Close redirect responses with use even when redirect validation fails, avoiding leaked response bodies.

Private 55-entry structural projection, same input digest: 36 loginUrl fields, 21 literal same-origin links, 12 dynamic forms, 3 foreign-origin links. Of the 21 same-origin links, 14 are supported non-root paths without query or fragment, 7 remain blocked. Known blocked lower bound 40 -> 32; not-yet-excluded upper bound 15 -> 23 (21 originally enabled). This is not production parser execution or live website acceptance. No private rules or credentials committed.

Two policy unit test methods and four local HTTP integration tests added; update older tests to retain dynamic login blocker assertions. Full CI pending. No website access performed.
