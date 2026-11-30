# WebView renderer loss — stage 1

Original strict Lint SARIF (run 46329325051, artifact 15337906688) reports 13 MissingOnRenderProcessGone locations. Four belong to the headless Cloudflare interceptor, four to JsHost, and five to BrowserClient / derived activity clients. Duplicate source locations are counted separately.

Stage 1 adds explicit renderer-loss callbacks to the two headless owners. The interceptor clears its WebView reference, releases its waiting latch and returns failure. JsHost destroys the dead WebView, rejects outstanding evaluations and plugin calls, and allows a later call to create a new realm. Boot and synchronous evaluations are bounded by timeouts. The bridge checks its owning WebView before posting replies. Plugins may need to be installed again by their caller; no automatic replay is attempted.

Stage 2 must handle the visible browser owner and derived activities, including lifecycle and asynchronous callbacks. This commit does not cover all 13 diagnostics. Neither a renderer-loss simulation nor a new Android build has been executed yet. The recovery code does not guarantee uninterrupted reading or preservation of in-flight plugin state.

## Stage 2 — foreground browser

BrowserClient now delegates renderer loss to BaseBrowserActivity. The dead view is detached and destroyed once, the browser is closed with RESULT_CANCELED, lifecycle children are cancelled, and back-navigation/lifecycle/late callback paths are guarded. BrowserActivity and CloudFlareActivity must not report success after renderer loss. Discord late callbacks are ignored. The user's recovery is to reopen the browser; no automatic reload or restoration of login form state is attempted. Real renderer-loss and cancellation tests are pending.
