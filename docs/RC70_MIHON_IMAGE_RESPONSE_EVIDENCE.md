# RC70 Mihon image response evidence

RC69 live GoDa: search/details/13 chapters/17 page addresses succeed, first page rejected as SVG. The inspector already uses the extension-owned getImage response. This is not proof of a valid vector page or of missing headers.

Upstream GoDa historical PR https://github.com/keiyoushi/extensions-source/pull/18526 changes the Chinese baozimhorg extension image CDN and migrates lib 1.4 to 1.6. Current installed extension version is unknown. Do not hard-code CDN replacement, bypass TLS, fabricate headers, or widen the API compatibility range (loader supports 1.4–1.6) without binary compatibility tests.

This commit adds bounded metadata to image rejection exceptions: final and initial hostname, HTTP status, normalized MIME, content length, observed prefix byte count/category, and presence (not value) of Referer/Origin. No raw body, URL path/query, header values, cookies or credentials are emitted. Hostnames can identify providers; share only deliberately. SVG remains rejected and unknown binary is not reclassified as valid.

Tests cover SVG evidence and redaction, unknown body under SVG MIME, XML-prefixed SVG. Existing raster correction and stream ownership unchanged. No live GoDa fix claimed. Next: collect installed extension package/version and compare with supported upstream versions, then compare reader behavior on an authorized public sample with the same extension/version. Run full CI and require live rendering before closure.
