# RC9-F — candidate acceptance

Base RC8: e36ea0795de72b78f464bfb40b45957b912bc6b9. RC7 CI passed; RC8 unit tests and strict Lint passed, remaining gates pending at freeze. Reconcile any subsequent upstream fixes before promotion.

Automated gates: exact candidate checkout; Chinese, online reader and library resource audits; full JVM tests (12 new RC9 declarations); strict preview Lint; instrumentation compile including expanded preference persistence test; shrink-enabled preview APK; exact-SHA artifact with checksum and commit record. No merge or public release.

Device gates (not yet run):
- Mixed content and text-only chapter seek, cancel, short tail, first/last/single block, shared-offset images, offline and orientation changes.
- Bookmark persistence, deduplication, cross-chapter jump, missing/uncached chapter, changed source configuration, variable-dependent seed, capacity and corrupt registry handling. Add/remove must not modify progress.
- Compact controls, immersive reveal/hide, prefetch switch, directory search and current chapter, full-width numbers, cached scope, return without chapter navigation, accessibility.
- Five palettes, three layout presets, font family, letter spacing, justification, reset, settings persistence, old preference schema and mixed-content checkpoints.
- Regression of RC7 source rules, RC8 library, local imports, local comic and novel readers, upgrade with compatible signing key.

No device runtime evidence, no real-source guarantee, no TTS. Preview artifacts expire after 14 days. Development of a subsequent candidate does not mark this version accepted.
