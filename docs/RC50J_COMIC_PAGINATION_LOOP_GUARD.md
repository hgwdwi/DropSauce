# RC50-J comic pagination loop guard

The engine previously stopped duplicate-only result pages but would issue another continuation if an adapter returned new work URLs together with the same cursor or a recent cyclic cursor. Keep the newly returned works and terminate pagination for that source. Each engine-scoped continuation carries at most 256 previously consumed opaque cursor strings; this is a bounded recent-history guard, not proof against arbitrary long cycles. Adapters are expected to issue advancing cursors. No source data, authentication changes, or live source verification are included.

Two JVM regression tests cover repeated and two-token cyclic cursors with distinct results. Existing normal pagination, stale handle, and duplicate-only tests remain. CI is required before acceptance; local private source preflight and device acceptance remain pending.
