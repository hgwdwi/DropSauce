# RC51-F integration gates

Fix a WebP restore trust gap: verify full static container structure on untrusted backup import before committing, and on full offline reads. Keep streaming hash/prefix audits unchanged for routine catalog scans. Restore adds at most one bounded WebP byte array at a time. A forged backup with a matching digest, filename and prefix but an ANIM chunk must fail closed.

Add real Android long-WebP tile decoding and a JPEG/PNG/WebP mixed chapter roundtrip through offline store, backup, restore, decode and CBZ. Add existing tile and stress suites to the emulator CI class list. All tests require CI execution. No source credentials or live websites used, no real network switch or physical-device acceptance yet. AVIF/GIF and animated WebP remain deferred; older readers cannot safely downgrade WebP libraries.
