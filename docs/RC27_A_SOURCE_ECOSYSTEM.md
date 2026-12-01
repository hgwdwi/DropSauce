# RC27-A source ecosystem compatibility plan

Base: RC26 candidate d41945f. No raw third-party source pack is bundled, installed or executed.

## Offline input inventory

Two user-provided exports were byte-identical (696742 bytes each, SHA-256 ac5da2722098029a651fd23ac110f6751700914c1cb9bf1fa251f55b4e90de32). One unique pack contains 54 entries, 52 type 0, 2 type 2, 41 enabled, 13 disabled, no exact duplicate URL strings. 36 have a loginUrl, 33 match heuristic JS markers, 52 contain at least one nonempty field that the current LegadoSourcePreflight flags; one has missing required rules. This is an offline field audit, NOT execution of Android preflight or live source validation. No original rules, credentials, URLs, or content are committed.

## Architecture and acceptance

- B: split import/metadata inspection from execution eligibility. Preserve raw source locally, isolate unsupported optional features, never silently run unsupported script or change authentication.
- C: test static rule parsing, request templates, pagination and metadata against synthetic/authorized fixtures; maintain explicit per-feature compatibility.
- D: validate existing LNReader plugin manifest/version compatibility and explicit install permissions against public upstream metadata, use authorized test data.
- E: validate existing Mihon protobuf/legacy migration, signing, package identity and update checks.
- F: add user-visible source diagnostics and source capability categories; separate text, manga, local import and account-dependent sources. Reference external clients for UX only; review their licenses before reuse.
- G: exact candidate CI and preview APK, device checks with user-selected authorized sources.

Candidate examples from user research: Wenku8, Linovelib, ESJ, LightNovel, Novelia, Masiro, official author-publishing platforms, and LNReader/Mihon/Legado ecosystems. Site reachability, permission to distribute content, current APIs and account requirements are unverified. No bypass of paid content, authentication or anti-abuse systems, no automatic source installation, no redistribution of unreviewed rule bundles. User-owned EPUB/TXT remains a first-class route.

RC27-A delivers an offline aggregate audit CLI and plan; no Android runtime functionality changed. Tests and real-source compatibility remain pending.
