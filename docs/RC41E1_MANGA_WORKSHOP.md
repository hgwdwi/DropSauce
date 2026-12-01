# RC41-E1 manga workshop foundation

Adds a separate versioned JSON draft format for manga, not a Legado novel source or Mihon extension. Version 1 contains source name, HTTPS base URL, keyword GET search template, search and chapter list selectors, page image selector and one explicit image attribute (src, data-src or data-original). The accepted CSS grammar is intentionally restricted to tags, IDs, classes, supported attribute presence and descendant/child combinators. No arbitrary JS, request headers, authentication, regex selectors, client rendering or dynamic extraction.

The offline preview runs on three user-supplied HTML samples, selects the first work and first chapter, and validates ordered image URLs. It requires unique same-origin HTTPS links, one title and anchor per row, and image elements only for page extraction. No network access or image decoding takes place; cross-origin CDN images are not accepted. Samples are limited to 65,536 characters, 4,000 nodes and 200 rows/pages. Strict failures reject the preview instead of silently skipping rows. This does not demonstrate real website compatibility, correct selected chapter identity or successful image decoding.

The novel source manager exposes a separate manga workshop draft editor, static validation, offline preview and explicit copy of validated JSON. Drafts are transient; they are not added to the novel registry or native search. No persistent manga registry, source activation, live retrieval, reader integration or APK acceptance yet.

Six new JVM test methods. CI compilation, lint and device testing pending. Next: bounded manga chapter retrieval and image validation, then integration into a separate manga source repository and reader.
