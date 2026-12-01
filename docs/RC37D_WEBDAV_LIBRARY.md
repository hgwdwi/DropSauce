# RC37-D: WebDAV remote library

Adds a protocol selector to the existing remote library browser. OPDS and WebDAV endpoint lists use separate local preferences. WebDAV uses HTTPS PROPFIND Depth: 1 with a bounded DAV multistatus response, accepts successful resource type properties, lists direct child folders and EPUB/CBZ/PDF files, and provides parent navigation through previously visited directories.

Only user-confirmed acquisition is supported. The shared downloader enforces HTTPS, same origin, 256 MiB file limit, storage checks, basic file signature validation and cancellation. Generic ZIP content types are accepted only for WebDAV EPUB/CBZ acquisitions; partial HTTP responses are rejected. Basic authentication stays in memory. No remote write methods, background crawling, remote deletes or uploads.

Limits: no HTTP, custom certificates, token authentication, cross-origin redirects, arbitrary non-book files, encoded separators or percent-ambiguous paths; directories with more than 500 members require a smaller server-side directory. TXT/CBR and additional formats are not included in this stage. No automatic Nextcloud/NAS discovery or real-server compatibility guarantee. Four new offline tests cover direct members, supported formats, unsafe URLs, failed properties and namespaces. Unit tests, strict lint, compile and on-device behavior remain subject to acceptance.

Reference: RFC 4918, https://www.rfc-editor.org/rfc/rfc4918.html.
