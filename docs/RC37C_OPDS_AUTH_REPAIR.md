# RC37-C OPDS authentication and regression repair

## Confirmed inherited failures
RC36 workflow run 46688817254 failed: 697 tests completed, 1 failed and 1 skipped. The mixed Legado registry test passed the same URL for both fixtures while expecting two independent entries. Corrected the test fixture to a distinct URL; duplicate-URL behavior remains unchanged. Strict Android Lint reported UnsafeImplicitIntentLaunch in LegadoSourcesDialog; switched to the existing AppRouter external-browser resolver, which selects an external package and excludes the app itself.

## New functionality
- Optional HTTPS Basic authentication with an in-memory, origin-bound session; no password persistence or browser forwarding.
- Password masking and explicit clearing. Credentials cleared on endpoint editing, server selection, authentication/fetch error, dialog closure and view destruction.
- Same-origin authenticated acquisition, byte-count or percent display, and user cancellation of the active OkHttp call during transfer.
- Two offline session tests; no live server credentials or network tests used.
- Existing import confirmation, file limit and local archive importer retained.

## Not yet verified
No final compile/lint/unit-test result or device acceptance at source commit. Real server authentication compatibility, UI lifecycle and cancellation under slow or interrupted network need testing. Only Basic authentication supported: tokens, OAuth, HTTP LAN, self-signed certificates, persistent secrets and WebDAV are deferred. Cancel is available during network transfer, not the final import. No background download manager or resume support.
