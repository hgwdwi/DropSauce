# Experimental Legado source compatibility

This document describes the RC7 candidate (based on RC6). It is a deliberately limited compatibility layer, not a claim of full Legado support. See the RC7 acceptance report for gates and limitations.

## Import and review

- Imports one JSON source object or an array of source objects.
- Input is decoded as strict UTF-8 and is limited to 4 MiB.
- At most 2,000 source entries are accepted per import.
- A source must be a text novel source (`bookSourceType` is absent or `0`) and provide `bookSourceName`, an HTTP(S) `bookSourceUrl`, and the required search, TOC, and content rules.
- Importing only creates a review list. A source is written to the app-private registry only after the user explicitly selects **Save source**. The review UI displays 100 candidates per page so larger imports can be reviewed in batches; the saved-source list is paged the same way.
- Unsupported fields and rule syntax are reported during preflight. Unsupported sources are not enabled for requests.
- A non-empty `loginUrl` is accepted only when it resolves to the same origin as `bookSourceUrl`. Import never opens it or sends a request; the user must explicitly tap **Open login page**.
- Only import source files from providers you trust. Saving a source allows the app to make user-triggered requests to that source's configured host. HTTP source traffic is unencrypted; prefer HTTPS when the provider supports it.

## Implemented rule subset

Required rules:

| Group | Required fields |
|---|---|
| `ruleSearch` | `bookList`, `name`, `bookUrl` |
| `ruleToc` | `chapterList`, `chapterName`, `chapterUrl` |
| `ruleContent` | `content` |

Recognized optional fields include search/book metadata, `ruleBookInfo.tocUrl`, `ruleToc.nextTocUrl`, `ruleContent.nextContentUrl`, and the bounded `replaceRegex` replacement rule.

The parser supports explicit CSS selectors, a small default-selector grammar (including indexed direct children), XPath node selections and limited relative attribute/text extraction, a bounded JSONPath subset (including property unions, reverse slices and single typed comparisons), source-local variables (`@put` / `@get`), fallback/concatenation operators, and bounded regular-expression replacement using RE2J.

Some `@js:` / `<js>` expressions are accepted by a restricted Rhino AST evaluator. This is **not** a general JavaScript runtime. It allows scalar expressions, selected string operations, and the `java.get`, `java.put`, and origin-restricted `java.ajax` bridge. Loops, assignments, user-defined functions, object/array construction, arbitrary properties, native Java objects, `eval`, and general WebView execution are not supported.

## Inherited Android network trust policy

The base application's `network_security_config.xml` is unchanged by this branch. It currently permits cleartext traffic globally and trusts both system and user-added certificate authorities. This is an inherited, app-wide policy, not a Legado-only setting. Same-origin checks in this feature constrain request destinations, but they do not encrypt HTTP traffic or prevent a user-installed CA from intercepting TLS. Prefer HTTPS sources and treat imported source files as trusted code/configuration.

## Requests and state

- Search requests support GET and form-encoded POST, bounded `{{key}}` and `{{page}}` substitutions, a small allowlist of request headers, and an explicit charset allowlist.
- Requests and redirects must remain on the configured source origin. Cross-origin book links, AJAX requests, and redirects are rejected.
- Redirects are followed manually, with a maximum of five hops.
- Requests use bounded connection/read/call timeouts. Response bodies are capped at 4 MiB.
- Directory pagination is limited to 20 pages; chapter-content pagination is limited to 10 pages. A traversal also has cycle, page-count, and aggregate-size limits.
- Sources without `loginUrl` use source-isolated cookies. Session cookies remain in memory; persistent cookies are stored in app-private files.
- Sources with a validated `loginUrl` use Android WebView's cookie store for that site after the user signs in through the in-app browser. The site may share that WebView session across imported source variants on the same origin. The app does not collect or store the account password. The source's **Clear cookies** action clears cookies visible to its origin.
- AJAX is GET-only, same-origin, bounded by a 250–30,000 ms timeout, and subject to the same response-size limit.
- Book and chapter variables are passed to their respective pagination rules. Variables are not shared between different books or chapters.

## Current UI workflow

1. Open **Explore → Legado sources (experimental)**.
2. Import a trusted JSON source file.
3. Review each detected source and its preflight issues.
4. Save only supported sources.
5. If a saved source has a same-origin login link, tap **Open login page** and sign in on the site's own page. Return to the source list; the next request uses the site's WebView cookies. Cookie presence is shown as a diagnostic only and does not prove the site accepted the session.
6. Search, manually load subsequent pages where supported, open a book, inspect its directory and enter the online reader. The preview list is capped at 200 chapters; the full reader uses a bounded directory.
6. Save one previewed chapter or the first ten chapters as a separate offline book, or add eligible books to the online shelf.
7. Optionally select trusted saved sources for first-page batch search/health probes. Batch mode excludes rule AJAX. From the shelf, find matching-title alternatives and explicitly add one while keeping the original and its checkpoint.

## Explicitly unsupported or not yet implemented

- General Legado JavaScript, `jsLib`, custom `loginUi` / `loginCheckJs` scripts, automatic credential submission, arbitrary request methods, arbitrary headers, and dynamic request configuration. The only login support is a user-triggered, same-origin browser page via `loginUrl`; no login script is evaluated.
- Cross-origin redirects, cross-origin chapter links, and cross-origin AJAX.
- Unrecognized source fields or rule syntax; these are not silently executed.
- Full source discovery, full-book background download, source synchronization, automatic cross-edition checkpoint migration, and general Legado compatibility.
- Real-world website compatibility has not been established by the local test suite. Site behavior, anti-bot challenges, TLS/network conditions, and provider-specific rules still require separate validation.

## Automated verification

The tests use synthetic fixtures and MockWebServer. They cover preflight, rule parsing, URL construction, redirects, cookies, source isolation, expression restrictions, HTML sanitization, pagination, and TXT/EPUB conversion. They do not contact public novel websites and do not replace device acceptance testing.

Run the unit tests with:

```bash
./gradlew :app:testGithubDebugUnitTest --no-daemon
./gradlew :app:lintGithubDebug --no-daemon
./gradlew :app:assembleGithubDebug --no-daemon
```
