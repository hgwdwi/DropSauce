# RC37-B: OPDS profiles and acquisition

## Implemented source changes

- Store up to 20 credential-free HTTPS OPDS endpoint URLs locally; explicitly save, load, or remove a server. Query strings and fragments are not saved.
- User-confirmed direct import for same-origin generic/open-access acquisition links with EPUB, CBZ or PDF media types.
- Reject insecure or cross-origin downloads, paid/borrow/sample acquisition relations and unsupported media types. Do not follow redirects.
- Stream to private temporary storage, cap downloads at 256 MiB, check available space, content type and basic file signatures, then reuse existing local archive import and duplicate detection. Clean temporary files on completion or failure.
- Other acquisition links retain browser handoff.
- Localized UI in English, simplified Chinese and traditional Chinese; four new unit test methods.

## Limits and acceptance

No credentials stored or transmitted, no HTTP LAN/self-signed TLS, no WebDAV/SMB/OPDS 2, no background downloader, no dedicated download progress/cancel UI. Basic ZIP/PDF signature validation does not prove structural validity or content safety. Real authenticated server compatibility and on-device importer behavior require independent verification. Source changes do not imply passing compilation, lint, unit tests, or installation. Only download material the user is authorized to access.
