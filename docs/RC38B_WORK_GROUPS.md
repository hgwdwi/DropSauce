# RC38-B candidate work groups

The combined novel search view now offers grouped and individual result modes. Candidate groups use NFKC-normalized title, author and media type; different declared languages stay separate. Unknown-language results can join a provisional group only if no conflicting known language is present. Missing authors, unknown media, variable-dependent Legado hits and same-source-only alternatives stay independent. Every native or Legado payload remains individually selectable; group metadata never changes persisted work IDs, favorites or reading progress.

These are candidate matches, not confirmed identical editions. Declared source language may differ from actual work language. No translated-title mapping, cross-language identity inference or automatic version switching is performed. Five offline test methods cover the grouping policy. The feature is limited to the RC38-A combined novel snapshot, not the main manga search results screen.

CI evidence: RC37-A and RC37-B both finished with the inherited mixed-source Legado fixture failure and UnsafeImplicitIntentLaunch lint error. RC37-C contains the targeted repairs. Later runs have not yet demonstrated a clean build. RC38-B requires full inherited unit tests, strict lint and preview APK validation before device acceptance.
