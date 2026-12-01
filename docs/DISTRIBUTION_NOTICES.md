# Distribution notices and release checklist

The fork is based on DropSauce (https://github.com/HuzaifaKhalid1311/DropSauce), which builds on work from the Kotatsu, Mihon and LNReader communities. Retain original copyright, authorship and license notices. The repository LICENSE contains GNU GPL version 3; this checklist does not relicense any upstream or third-party component.

Before distributing a binary:
- Publish or provide the exact corresponding source, including fork changes and relevant build scripts, under applicable terms; preserve the license text and modification history.
- Inventory the resolved dependency graph, native libraries and submodules, assets, fonts and included notices for the exact flavor. In particular review the JPEG XL decoder and its recursive dependencies, and GitHub-only junrar (the Gradle source explicitly distinguishes the non-free RAR dependency from F-Droid). Do not assert blanket third-party license compatibility before this review.
- Review packaged notices: Gradle currently excludes META-INF/README.md and META-INF/NOTICE.md from packaged resources. Ensure required notices are actually provided through an appropriate distribution mechanism; this document alone is not a complete notices bundle.
- Verify release APK package, certificate, SHA-256, version and build lineage. Do not advertise upstream downloads or upstream certificate fingerprints as the fork's.
- Verify content provenance: no built-in books or manga intended; external user-imported files, sources and extensions have their own rights and terms.
- Record completed review and evidence in the release checklist. No public distribution authorization follows from this draft.

Known gaps: full resolved component license inventory, packaged notice audit, external service policy, asset provenance review, production signing and actual release evidence remain pending. This is a preparation checklist, not a legal opinion or completed compliance audit.
