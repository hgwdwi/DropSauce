# RC20 QA round 2

Host execution of scripts/generate_rc20_import_fixtures.py was performed from an exact local copy verified with git hash-object against repository blob 767524f1a86467a4ed60d35c178965f53bce7a00. All six generated files matched manifest hashes. EPUB mimetype first/stored, ZIP integrity, all XML parse and two spine items verified. UTF-8, GB18030 and Shift_JIS decoded and re-encoded identically. CBZ ZIP integrity, three decoded 240x320 PNGs and distinct stripe counts verified. PDF parsed as two pages with expected labels and rendered locally. These are synthetic file format checks, not Android reader/import tests.

Added seven bundle verifier unittest cases: valid synthetic bundle, tampered APK, wrong commit with updated checksums, duplicate and traversal entries, missing entry, actual package mismatch, actual certificate mismatch. APK inspection is mocked; do not treat these as signature verification. Run python scripts/test_rc20_acceptance_bundle.py in checkout. Test declarations are not yet executed.

Candidate stays 0722dc050d0163518720092a648e03f6fcab3d0b. RC19 assembly and RC20 JVM execution in progress at initial inspection; no candidate APK or device installation verified. All acceptance matrix cases remain NOT_RUN. No production changes, merge or release.
