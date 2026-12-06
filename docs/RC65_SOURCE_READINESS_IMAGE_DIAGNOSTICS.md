# RC65 — self-hosted source readiness and image diagnostics

Based on RC64 6468dea3cc27db52a646d2495596b2f964deefc9. Device evidence: Komga variants emitted relative /api/v... URL errors; Goda emitted connection abort and a separate SVG response error; Komiic later returned results.

- Global search skips unconfigured known Komga packages; direct repository listing refuses invalid base URLs before network operations. No extension is removed or disabled, and live preferences are checked again on the next search. Other extensions are unaffected.
- Classify SocketException (including reset/abort) as CONNECTION; existing foreground comic-image retry policy can recover at most once when explicitly enabled. No new automatic search replay.
- SVG MIME is explicitly diagnosed as a possible placeholder/non-raster page in the health report. It remains a failure: do not parse arbitrary XML, accept SVG into raster cache, bypass site restrictions, or assume an actual placeholder without evidence.
- Regression tests cover URL policy, connection errors, SVG rejection. CI builds the existing Preview variant.

Limits: no live GoDa response body or installed extension version was captured. Actual SVG root cause and live search/read success remain unverified. Komga URL check does not validate server credentials or reachability. Preview signing migration is separate. Do not merge/release until device acceptance.
