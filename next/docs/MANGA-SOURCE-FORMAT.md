# Native manga source format v1

The native manga engine is independent of Legado. Each source entry is one JSON object with schema = "tsubaki-manga-source" and schemaVersion = "1"; import/export files contain a JSON array of these entries. It is not a Mihon extension APK and is not a Legado book-source export.

## Supported contract

- HTTP(S) GET only; redirects are followed by the transport.
- Source-specific request headers are supported.
- Search URL placeholders: {{keyword}} (UTF-8 URL-encoded), {{page}}, and {{baseUrl}}.
- CSS selectors are evaluated with Jsoup.
- Selector suffixes: @text, @ownText, @html, @href, @src, or any HTML attribute such as @data-src.
- Relative URL templates are resolved against the source base URL; links extracted from HTML are resolved against the declaring page. All resolved URLs must use HTTP(S).
- JavaScript, WebView rules, POST, XPath, JSONPath, and arbitrary code are not executed.
- Bounds: 200 search pages, 100 results per search, 100 HTML pages per chapter directory or image list, 2,000 chapter rows, 500 image URLs per chapter.

## Example

```json
{
  "schema": "tsubaki-manga-source",
  "schemaVersion": "1",
  "name": "Example manga source",
  "baseUrl": "https://manga.example.test/",
  "headers": {
    "User-Agent": "Mozilla/5.0",
    "Referer": "https://manga.example.test/"
  },
  "search": {
    "url": "/search?q={{keyword}}&page={{page}}",
    "itemSelector": ".comic-card",
    "title": ".title@text",
    "detailUrl": "a.detail@href",
    "cover": "img.cover@data-src",
    "author": ".author@text",
    "latestChapter": ".latest@text"
  },
  "detail": {
    "title": "h1@text",
    "description": ".summary@text",
    "cover": "img.cover@src",
    "author": ".author@text",
    "artist": ".artist@text",
    "genres": ".genres .genre@text",
    "status": ".status@text",
    "alternativeTitles": ".alternative-titles .title@text",
    "chapterListUrl": "a.chapter-index@href"
  },
  "chapters": {
    "itemSelector": ".chapter-list a",
    "title": ".title@text",
    "url": "@href",
    "chapterNumber": ".number@text",
    "dateUpload": ".date@data-timestamp",
    "scanlator": ".scanlator@text",
    "locked": ".locked@text",
    "nextPageUrl": "a.next@href"
  },
  "pages": {
    "itemSelector": ".reader-page img",
    "imageUrl": "@data-src",
    "nextPageUrl": "a.next@href"
  }
}
```

## HTML pagination

- `chapters.nextPageUrl` and `pages.nextPageUrl` are optional CSS extraction rules. Omit them for single-page directories or chapters.
- When present, the rule must extract a normal HTTP(S) link from the current HTML page. Relative links are resolved against the page that contains the link, not the source root.
- Chapter URLs and image URLs are also resolved against the HTML page that declares them.
- Repeated chapter URLs and image URLs are deduplicated while preserving first-seen order.
- Optional detail selectors: `author`, `artist`, `genres`, `status`, and `alternativeTitles`. List selectors return all matching elements; comma-like separators inside a matched value are split into individual labels.
- Optional chapter selectors: `chapterNumber` (numeric), `dateUpload` (Unix seconds, Unix milliseconds, or ISO date/time), `scanlator`, and `locked`. Missing metadata is left blank rather than guessed.
- Pagination stops when the next-link rule is absent or returns an empty value. Repeated page URLs are rejected as a loop, and exceeding 100 HTML pages is a hard failure rather than silent truncation.

## Verification semantics

A successful test() only proves that the source base URL returned non-empty HTML. It does not prove search, chapter parsing, image URL extraction, image download, or image decoding. The app must keep those stages distinct. A source must not be marked image-ready until a real chapter's image URLs have been fetched and decoded successfully.

Newly imported sources must remain disabled. Do not commit personal source definitions, cookies, or account data to the public repository.
