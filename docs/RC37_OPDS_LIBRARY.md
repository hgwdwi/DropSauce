# RC37 OPDS library browser

Scope: unauthenticated HTTPS OPDS 1.x Atom feeds. The user enters an endpoint and explicitly loads it from the Legado source-management screen. Navigation and next-page links are restricted to the same origin. Acquisition links are displayed and opened externally only on explicit user action; downloaded files can use the existing local import flow.

- Supports titles, authors, subsection links, next pages, and acquisition links.
- Limits feeds to 2 MiB and 500 entries per page; bounded timeouts.
- Rejects HTTP, embedded credentials, redirect responses, DTD/entity declarations, non-Atom feeds and xml:base overrides.
- No background fetching, embedded credentials, automatic acquisition, or third-party content bundled.
- English, simplified and traditional Chinese resources.
- Four offline unit test methods; not executed at time of source commit.

## Compatibility boundaries

Komga, Kavita and Calibre may expose OPDS 1.x endpoints; server versions, authentication methods, and real-world compatibility require device testing. HTTP LAN servers, Basic authentication, self-signed TLS, OPDS 2 JSON, automatic file ingestion, WebDAV and SMB are not implemented by this change. No public server URL is preconfigured. Redirects and cross-origin navigation are deliberately disabled in this first stage.

## Acceptance

Run full inherited regression suite, lint, instrumentation compilation and preview APK build. Test against a user's authorized HTTPS feed. Verify browser acquisition and existing manual EPUB/CBZ/PDF import independently. Future work should add authenticated server profiles, safe credential storage and explicit download/import with file limits and cancellation.
