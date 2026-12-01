# RC41-E2 manga live preview

The validated manga draft can perform a user-confirmed keyword search, select a work, fetch its directory, select a chapter, extract ordered image URLs, and explicitly load one selected image. Each operation requires confirmation of its exact URL. First 20 works and chapters are displayed. The chapter accepts up to 200 ordered unique page URLs. No automatic traversal, prefetch, login, scripts, redirect following, cookies, custom headers or access-control bypass.

HTML requests remain same-origin HTTPS; one optional exact HTTPS image-only CDN origin can be configured for the session. No automatic CDN discovery or wildcard/subdomain matching. Image downloads do not send reader cookies or a custom Referer. The CDN is not persisted in the source schema. JPEG and PNG only, exact response MIME, existing decoder bounds and raster signature validation, maximum 4 MiB encoded, 8192 pixels per side and 16 million pixels. The preview bitmap is downsampled to at most 1024 pixels per side and 4 MiB allocation; the visible preview holds one bitmap. No disk cache or full reader integration.

HTML is capped at 256 KiB and 65,536 decoded characters; each request has a 30-second call timeout, with coroutine cancellation wired to the call. Errors are generic; no HTTP response bodies are surfaced. Use only authorized public content. Sources that require redirects, cookies, unsupported encodings, WebP or custom image headers may fail.

Five offline JVM test methods added for URL scope and extraction. No real site requests or Android bitmap runtime validation were performed during development. Full CI and device acceptance pending. Next stage: persistent registry, explicit source activation and reader integration.
