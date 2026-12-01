# RC39-B source diagnostics

Native global search now classifies typed failures (DNS, connection, timeout, TLS, proxy, authentication, interactive verification, forbidden, rate limit, not found, server, parse, unsupported, IO and unknown). Known HTTP exceptions use the numeric status; arbitrary error text is not used to infer status. Bounded cause traversal avoids unbounded chains. Cancellation is excluded. Only the failure category is added to the optional health ledger, with older records remaining readable. No exception messages or URLs are added to that storage.

A failed source's retry action now offers diagnosis and explicit retry. Other enabled (or pinned, when that filter is active) sources with successful nonempty results for the same completed search scope are eligible alternatives, limited to ten. Healthy sources rank first; remaining ranking uses observed result count. Genre text fallback, local, history and favorites are excluded. Selection opens the existing source results route. No automatic requests, retry loops, disabling, access-control changes, migration or equivalent-edition claims. This is search-level guidance, not a verified source replacement for a particular work.

Four JVM tests added. Full compile, lint, CI and device acceptance are pending.
