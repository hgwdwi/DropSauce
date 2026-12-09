# Legado compatibility and migration notes

## Implemented in the current first-pass engine

- HTTP(S) GET with source headers and a default User-Agent.
- \`{{key}}\`, \`{{page}}\`, and \`{{baseUrl}}\` URL placeholders.
- CSS selectors plus Legado \`class.\`, \`id.\`, and \`tag.\` shorthand.
- Chained \`@\` selectors, indexed selectors, and \`!index\` exclusion.
- \`@text\`, \`@textNodes\`, \`@ownText\`, \`@html\`, \`@all\`, \`@href\`, and \`@src\`.
- \`&&\` concatenation, \`||\` fallback, and \`%%\` interleaving.
- \`##regex##replacement\` post-processing.
- Bounded TOC pagination (maximum 20 pages).
- Bounded in-chapter content pagination (maximum 20 pages), with cycle detection and explicit truncation status.
- Paragraph and line-break preservation for `@text` / `@html` extraction.
- Previous/next chapter navigation in the reader UI.
- Source import/export retains the complete original JSON, including unknown fields.
- Repeat imports use stable source IDs to avoid duplicating identical source definitions.

## Not implemented; never silently executed

- JavaScript / WebJS / WebView rules.
- XPath and JSONPath rules.
- POST request templates.
- Arbitrary dynamic templates beyond the three placeholders above.
- Login workflows, source-specific cookie sessions, anti-bot challenges, and CAPTCHA.
- POST/JavaScript/WebView-based pagination rules. CSS/GET in-chapter pagination is supported up to 20 pages with cycle detection; longer chapters report truncation.

An unsupported rule produces an explicit compatibility error. The imported JSON remains intact so the source can be re-tested after the relevant engine capability is added.

## Audit of the recovered 55-source backup

Static rule-shape audit only; this is not a live network test and does not prove that any website is currently available.

| Classification | Count | Meaning |
|---|---:|---|
| BASIC_CSS_GET | 13 | Core rules fit the current parser subset; still requires live search/detail/TOC/content acceptance |
| ADVANCED_RULES_REQUIRED | 36 | At least one required/used rule needs JS, XPath, JSONPath, POST, WebView, or an unsupported template |
| MISSING_CORE_RULES | 3 | Search, chapter, or content rules are incomplete / not keyword-searchable |
| NON_TEXT_SOURCE | 2 | Declared source type is not text novel |
| INVALID_BASE_URL | 1 | Source base URL is not HTTP(S) |

The app shows these counts at import time. A CSS/GET candidate is not labelled as usable until the user completes a real search, detail, chapter-list, and content request.

## Database migration

Room schema version 2 adds \`ruleCompatibility\` with a non-null \`UNKNOWN\` default. The app includes a version 1 → 2 migration using \`ALTER TABLE\`; existing local source rows are retained. No clear-data or uninstall step is part of the migration.
