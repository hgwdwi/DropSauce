# RC51-C foreground comic image retry

Reuse existing localized failure categories. Preserve typed HTTP status and underlying I/O exception causes in the workshop transport; validation rejection remains non-retriable. Foreground page fetch may retry once after 750 ms on timeout, DNS, connection or server failures. Cancellation propagates unchanged. Unknown I/O, authorization, TLS, rate limits, validation failures and decoding errors are not automatically retried. Cache writes, offline-only reads, background prefetch and batch downloads are outside the automatic retry scope. Every retry checks source availability again and obtains a fresh response, under the existing per-page gate. This does not implement a cross-request negative cache or change native Mihon reader retry behavior.

Six JVM regression methods cover the policy. Full build, real-source and device verification pending.
