# RC52-B Mihon image request parity

The native PageLoader first calls repository.getImageStream and requests fallback headers only if the repository returns null. The neutral Mihon adapter previously called getImageRequestHeaders first, even when getImageStream supplied a source-owned response. Stateful imageRequest implementations may regenerate signed headers or consume request state. Match native order: resolve, request extension-owned response, then obtain headers only on null fallback. Preserve cancellation and response ownership; cleanup failures must not replace the original exception.

Add one JVM regression test for extension-owned responses (zero fallback header calls) and strengthen the existing cancellation test. Existing null-response test retains the fallback header contract. No change to native reader, extension authentication, URL policy, cache keys, or automatic retry behavior. Native URL-keyed caching and custom source-scoped cache semantics remain different. No live extension verification yet; CI required.

