# RC10-A/B — source discovery

The saved Legado source list now filters local metadata by name, URL and declared group (NFKC/case-insensitive). The status selector distinguishes enabled compatible, disabled compatible and unsupported records. Search, status and pagination restore from a bounded Bundle. Import candidates retain individual review and save controls. The filter never executes source rules or contacts websites; compatible status is static preflight, not proof a site works.

Batch search offers a separate source filter, visible-match count, explicit select-visible up to the existing ten-source cap, and clear-selection. Filtering does not silently deselect hidden choices or start network requests. The run button remains explicit and validates the selected source fingerprints against the current registry before invoking existing bounded search. Request concurrency, timeout, per-source result limit and restricted AJAX behavior are unchanged. The batch selection and report are not persisted across process death.

Four new JVM test declarations and ten new resource keys in each of English, simplified Chinese and Japanese. Device gates: saved-list filter and restoration, disabled/unsupported status, large source sets, hidden selections, cap, stale source mutation, cancellation, and empty results. Gradle and real-source checks pending RC10-F.
