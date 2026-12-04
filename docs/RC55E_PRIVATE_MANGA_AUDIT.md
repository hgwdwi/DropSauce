# RC55-E local manga compatibility audit

The audit runs the exact production static manga converter and redacted stage diagnostics. It does not call source servers, write registries, enable sources, or export converted JSON. Only explicitly typed manga and exact manga-group review candidates appear in the report; sourceOrdinal is the one-based position in the original export. A static success does not establish runtime or live compatibility.

## Windows local execution (JDK 17, existing Android build environment)

Use a checkout of this candidate, not the main branch. Replace the input and output examples with local paths. The output must be new, outside the checkout, and its parent directory must already exist. Run only on authorized source exports, never in CI.

```powershell
$env:DS_MANGA_AUDIT_CONFIRM = 'LOCAL_ONLY'
$env:DS_MANGA_AUDIT_INPUT = 'E:\Private\sources.json'
$env:DS_MANGA_AUDIT_OUTPUT = 'E:\Private\manga-audit.json'
try {
    .\gradlew.bat :app:testGithubDebugUnitTest --tests 'org.koitharu.kotatsu.legado.LegadoMangaCompatibilityAuditTest.localPrivateAudit' --rerun-tasks --no-daemon --console=plain
    if ($LASTEXITCODE -ne 0) { throw 'AUDIT_FAILED' }
    if (!(Test-Path -LiteralPath $env:DS_MANGA_AUDIT_OUTPUT)) { throw 'AUDIT_REPORT_MISSING' }
} finally {
    Remove-Item Env:DS_MANGA_AUDIT_CONFIRM,Env:DS_MANGA_AUDIT_INPUT,Env:DS_MANGA_AUDIT_OUTPUT -ErrorAction SilentlyContinue
}
```

Dependencies may be downloaded by Gradle; add --offline only if all dependencies are cached. Do not upload the original source file or local Gradle diagnostics. The report itself excludes names, URLs, headers, arbitrary keys, rule values and exception messages. It retains source ordinals and fixed issue codes.

## Interpret results

- media.explicit_type: group label only; requires manual media classification.
- source.base_url, source.name: base origin or name outside converter constraints.
- source.header, source.loginUrl, source.jsLib and other fixed source codes: nonempty extra behavior outside this conversion subset. source.extra indicates an unlisted nonempty field.
- search.request: search template outside the single same-origin query subset.
- search.rows/title/link and chapters.rows/title/link: missing or unsupported explicit CSS rules.
- search.group, chapters.group, pages.group: missing or malformed rule object.
- search.extra, chapters.extra, pages.extra: nonempty unsupported extra stage semantics.
- pages.image_rule: missing or unsupported explicit image attribute/selector.
- candidate.production_validation: production parser rejected the combined configuration despite stage checks.

The candidate is never enabled, converted or imported as a side effect of audit. CI runs synthetic fixtures only; the local test is skipped without the explicit opt-in environment variable. No actual private 55-source report or original three-rule compatibility result is asserted in this change.
