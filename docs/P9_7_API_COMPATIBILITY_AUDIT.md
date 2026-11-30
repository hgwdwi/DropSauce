# P9.7 — Android API compatibility audit

Source: original strict lint run 46329325051, artifact 15337906688 (834019d). Review target: 193ccf45bc0de571a62e10d81b9ac7451f734726.

The 15 historical NewApi occurrences have existing source-level repairs on the cumulative repair branch. Do not count them as new fixes or as verified lint reductions.

| Area | Historical occurrences | Current protection |
| --- | ---: | --- |
| Selection decoration and press animation | 2 | API 33 guard for getDurationScale; older devices use areAnimatorsEnabled |
| EPUB URL decoding | 1 | UTF-8 string charset overload |
| MainActivity bar blur | 3 | API 33 guards, plain scrim fallback |
| Continue-reading, statistics and streak widget theme calls and theme overload | 6 | WidgetTheme.apply guards API 31 centrally |
| Stats widget tint | 1 | API 31 guard |
| Theme switch cutout fields | 2 | API 28 guard |

The two related InlinedApi cutout reports also have a source-level API 28 guard. minSdk stays 26. Exact-head compile/lint and device checks remain required; no claim of a clean lint report.

First remaining CheckResult repair: bundled-region bitmap decoder now checks Rect.intersect before cropping, fails explicitly for a nonintersecting region, and recycles the decoded source on pre-crop failures. No lint baseline or suppression is introduced.

Acceptance: Android API 26/28/31/33+ smoke checks for the relevant fallback paths, valid JPEG XL/AVIF thumbnails, invalid-region failure without bitmap leaks, and full preview lint.
