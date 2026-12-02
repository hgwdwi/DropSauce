# RC42-J — Comic Source Operation Deadlines and Response Cleanup

## Scope

RC42-J bounds the non-search operations that can stall the online comic reader:

- Chapter directory loading
- Chapter page-list loading
- Source-owned page-content resolution (final URL, request headers, and optional OkHttp response)

Search and paged search retain their existing 30-second per-source deadline.

## Runtime behavior

- Non-search comic source operations have a configurable 45-second deadline by default.
- An operation that exceeds its own deadline raises `ComicSourceOperationTimeoutException`.
- The engine uses a timeout boundary that does not translate caller cancellation into a source timeout. Leaving the reader, changing the active task, or cancelling a parent scope remains cancellation.
- The timeout is cooperative: suspend operations are cancelled; synchronous extension code that blocks without suspension cannot be forcibly interrupted by coroutine cancellation.
- This stage does not automatically retry requests. The caller can expose an explicit retry action without creating retry storms against third-party sources.

## Image response ownership

- A source-owned OkHttp `Response` is transferred to the shared reader only after URL validation and a final coroutine-active check.
- Mihon and custom CSS adapters close a response if cancellation or validation prevents the response from being transferred.
- Invalid resolved URLs close their response before the engine rejects the result.
- Once a response is returned to the reader pipeline, the reader remains responsible for closing it after consuming the body.

## Regression coverage

- Engine tests verify chapter, page-list and page-content deadlines.
- Engine tests verify caller cancellation remains cancellation.
- Mihon adapter tests verify an image response is closed when cancellation arrives immediately after response creation.
- Custom CSS adapter tests verify the same response-cleanup behavior.
- Existing source identity, URL validation, pagination and image transport tests remain in the suite.

## CI and acceptance

The RC42-J workflow runs the complete JVM unit suite, strict Preview lint, Android instrumentation compilation, and Preview APK assembly with commit provenance.

The RC42-I emulator workflow is also enabled for PRs targeting the RC42-H branch so the custom CSS image response can be exercised through the Android bitmap decoder on API 35.

A passing CI run does not replace physical-device checks for source loading, slow connections, page navigation, and retry UX.
