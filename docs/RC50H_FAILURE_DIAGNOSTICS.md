# RC50-H source failure diagnostics and production audit comparison

Reuse RC39 SearchFailure classification in novel batch search. Typed HTTP failures and known login stops propagate the existing classifier categories; no raw exception message is stored on Probe. Existing success/empty/failed/timeout statuses and result aggregation remain unchanged. The three batch displays reuse existing localized error labels. Unknown failures are not guessed. No automatic retry, authentication, request or persistent source-health behavior is added. A failed search does not prove permanent site unavailability.

Run the private production preflight from a clean checkout with the existing scripts/rc50/Invoke-RC50SourceCompatibilityAudit.ps1. Keep the original JSON local. To quantify changes, run the audit on the baseline and candidate against the same byte-identical input, then:

    python scripts/rc50/compare_production_preflight.py baseline.json candidate.json --output delta.json

The comparison validates schema, input SHA-256 and size, ordinal sequence, entry flags and counts; rejects non-production structural projections; emits gained/regressed/changed ordinals without copying rule data or exception messages. A report's own metadata is not a cryptographic attestation that the parser really ran; preserve the separate runner provenance and exact commit records. This is static compatibility, not live reading evidence.

Two Kotlin regression methods plus five Python comparison test methods added. Full CI pending. The RC50-G structural bounds remain unchanged (23 not excluded, 32 known blocked, 21 originally enabled among those). No actual private production preflight or website access in this change.
