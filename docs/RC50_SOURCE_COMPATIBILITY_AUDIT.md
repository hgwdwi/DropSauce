# RC50 source compatibility audit

Base: RC49 candidate 269f0335915e3112c2d8f8472f42e6657bdf795f.

## Scope
The private combined source export contains 55 distinct raw URLs. A partial structural check identified at least 49 blocked records under the current preflight field restrictions. Six records are not excluded by that limited check; four are originally enabled. These are bounds, not production parser results or website availability. Do not commit the private source JSON, raw rules, credentials, or reading content.

## Production preflight
The updated LocalSourceCompatibilityAuditTest calls the actual production LegadoSourcePreflight.inspect on an explicitly selected local source export. It produces schema v2, sanitized issue codes, stage-specific blocking counts, one-based source ordinal, input digest and original enabled state. Unknown optional rule names are mapped to OTHER. It performs no network requests, source-store mutation or rule execution. CI executes synthetic fixtures only; the private input remains local.

Run from a clean Windows checkout of this branch, with a working JDK/Android SDK and Gradle dependencies:

    powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\rc50\Invoke-RC50SourceCompatibilityAudit.ps1 -SourceJson "E:\Downloads\DropSauce-RC34-personal-sources.json"

An optional ExpectedCommit pins the checkout to a full SHA. Report and provenance output go to a new Downloads directory by default. Gradle may need network access for build dependencies, not for source websites.

## Next
Prioritize observed blockers only after production static audit. Keep login, arbitrary JS, authentication, URL/redirect and request limits fail-closed. Do not treat an ignored field as a working feature. Use authorized test content for subsequent live reading checks. Separate manga from novel sources. Physical-device and website tests remain pending.
