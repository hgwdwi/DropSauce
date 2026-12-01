# RC37-E OPDS 2 catalog compatibility

Reference: https://specs.opds.io/opds-2.0.html

The existing HTTPS OPDS transport advertises JSON and Atom and detects the actual response format. The OPDS 2 parser maps publication metadata, authors, navigation, group self links or inline entries, next-page links, and acquisition links into the existing directory UI. Language maps prefer zh, ja, en, then the first string. Same-origin navigation, session-only Basic authentication, bounded input, JSON depth limit, and manual-confirmation acquisition remain in force. Non-direct acquisitions (including price, indirect acquisition and availability) are browser handoffs only; no DRM, commerce, borrowing or templated search is performed.

Limits: subset of OPDS 2 (no facets, OPDS authentication documents, OAuth, streaming publications, cover rendering or individual publication manifests). No live NAS service compatibility is claimed. Five offline test methods were added. Existing OPDS 1 and WebDAV remain separate parsers. Build, lint and device acceptance are pending.
