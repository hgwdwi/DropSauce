# P9.10 ThreadConstraint repair candidate

Base: 86c325563966d3dc9417680a89a362a3b499e71c; CI run 46336849004; lint artifact 15341142024. The report contains three ThreadConstraint errors (Activity:103, Client:29, ReaderViewModel:604). Unit-test step succeeded.

- Move clearance cookie lookup to Dispatchers.IO, including the initial snapshot before WebView navigation. The injected MutableCookieJar contract is WorkerThread, including the SharedPreferences fallback. Keep WebView operations and callback state on the lifecycle main scope. Serialize page-start checks and invalidate pending checks on reset; recheck renderer/lifecycle usability after suspension. This changes cookie observations to asynchronous ones; timing must be verified on a device.
- Read SavedStateHandle inputs on Main.immediate, retain the absent-versus-null branch distinction, and leave chapter loading and history lookup on the existing background context. Explicitly keep notifyStateChanged on Default in the details collector.
- No new lint suppression or baseline. No release or merge. Verification pending: full unit tests and strict lint; manual challenge success, manual retry, renderer loss, hidden timeout, local EPUB/CBZ, remote manga, branch and restored reading position.

Source audit only; Android compilation and device tests not executed in this edit.
