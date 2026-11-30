# Strict lint triage — initial audit

Evidence: preview run 46329325051, artifact 15337906688, commit 834019d. Android Lint 9.4.1 reports 94 errors, 0 warnings, 1 hint; errors span 53 primary files. Warnings-as-errors is configured. Counts are diagnostic occurrences, not necessarily distinct defects.

| Rule | Error occurrences |
| --- | ---: |
| LocalContextGetResourceValueCall | 21 |
| NewApi | 15 |
| MissingOnRenderProcessGone | 13 |
| RestrictedApi | 8 |
| FlowOperatorInvokedInComposition | 8 |
| CheckResult | 4 |
| UseCompatTextViewDrawableXml | 3 |
| EmptySuperCall | 2 |
| InlinedApi | 2 |
| VectorRaster | 2 |
| AndroidGradlePluginVersion | 2 |
| UnsafeOptInUsageError | 2 |
| UselessParent | 2 |
| AlwaysShowAction | 2 |
| Other single-occurrence rules | 8 |
| Total | 94 |

Only one error has a primary location in a file changed by PR #4: LocalListViewModel EmptySuperCall. That call also exists on the PR base branch. The other 93 locations are outside the changed-file list, but this is NOT a base-branch lint run and cannot prove all findings are legacy: analysis configuration and cross-file effects can differ.

First repair candidate: remove two empty super.onCleared calls after checking inheritance and preserving local cleanup; use the pre-API-33 URLDecoder string charset overload in EPUB navigation. These are targeted edits, not verified reductions.

Prioritize runtime risk: API guards, notification permission, ignored return values and WebView renderer failures; then Compose lifecycle/resources and layout issues. Toolchain upgrade suggestions should be handled separately, not by speculative upgrades. No baseline or disabled check added. Do not claim strict lint passed until rerun. A future baseline, if needed, must derive from a comparable base run and be reviewed rather than generated automatically from candidate errors.
