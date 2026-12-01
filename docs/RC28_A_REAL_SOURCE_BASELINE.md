# RC28-A real source compatibility baseline

Base RC27 candidate cf54c08; RC27 CI not yet complete. User-provided exports identical, 54 entries. Offline comparison with the exact RC27 preflight: 43 entries have at least one currently blocking top-level field or non-text type; 11 remain before other syntax checks, 7 of those enabled. Field counts: loginUrl 36, bookUrlPattern 18, loginUi 12, jsLib 9, concurrentRate 6, loginCheckJs 3, coverDecodeJs 0. Counts overlap. This is a lower bound on blocked entries and upper bound on static-compatible entries, NOT executed Android preflight or live reading.

New JVM test LocalSourceCompatibilityAuditTest invokes the production LegadoSourcePreflight directly on an explicitly selected local file. Synthetic test always runs; the local audit is skipped unless both environment paths are supplied. Report uses one-based source ordinal, input SHA256, enabled/compatible flags, aggregate and per-entry blocking reasons and inactive features. No source names/URLs/raw rules in report (unknown field names can occur in diagnostics; review locally before sharing), no source store mutation, HTTP or script execution. Existing report cannot be overwritten. Maximum 4 MiB bytes, strict UTF-8. No input committed or sent to CI.

Windows local invocation from repository checkout on this branch (existing Android SDK/JDK required):

    $env:DROPSAUCE_SOURCE_AUDIT_INPUT = (Resolve-Path "E:\Downloads\shareBookSource.json").Path
    $env:DROPSAUCE_SOURCE_AUDIT_OUTPUT = "E:\Downloads\DropSauce-RC28-A-" + (Get-Date -Format "yyyyMMdd-HHmmss") + ".json"
    try {
      .\gradlew.bat :app:testGithubDebugUnitTest --tests "org.koitharu.kotatsu.legado.LocalSourceCompatibilityAuditTest" --no-daemon --rerun-tasks
      if ($LASTEXITCODE -ne 0) { throw "Local audit failed" }
      Get-Content $env:DROPSAUCE_SOURCE_AUDIT_OUTPUT -Raw
    } finally {
      Remove-Item Env:DROPSAUCE_SOURCE_AUDIT_INPUT, Env:DROPSAUCE_SOURCE_AUDIT_OUTPUT -ErrorAction SilentlyContinue
    }

Do not run with private environment paths in shared CI. Exact compatibility results not yet measured; this turn lacks a complete local Gradle/JVM dependency cache. Review local report before sharing; do not redistribute original sources.

Next B: prioritize verified blockers, preserve request/authentication limits; C: fixture-backed directory and illustration behavior; D: selected authorized novel plugin execution; E: source diagnostics and switching; F: discovery and regression; G: CI preview and device acceptance. No automatic source installation or production merge.
