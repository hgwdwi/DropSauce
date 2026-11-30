# RC4-A light novel illustration extraction

Base: 3ba6e52f61d9450f2346df4ce486e2ca8677a667 (RC3 verified source, not the RC3 preview packaging branch).

Implement opt-in pure HTML extraction that retains same-origin HTTP(S) img candidates, resolves relative/lazy URLs and removes active content/foreign URLs. Max 40 images per extracted page. No remote requests or image bytes yet. Existing text-only path stays default, including replacement rules. Five regression tests added, not yet executed. The RC4-B task is bounded image downloads, image MIME/signature/dimension validation and embedded EPUB assets; RC4-C wires save and preview UI, handles replacement-rule semantics and pagination-wide limits, and runs integration tests. Local illustrated EPUB remains unchanged. CDN hosts, external redirects, image-only remote preview and full-screen illustration viewer require separate work. No production merge, release or APK.
