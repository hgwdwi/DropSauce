# RC20-E — final preflight and publication blockers

RC19 candidate e3633f868afaee0028189541393ca57f5898dd11 remains the branch base (comparison at entry: zero commits behind). Run 46567229233 passed JVM, both RC18 and RC19 exact-method result gates and strict lint. Instrumentation compilation was running at the last inspection; no RC19 APK confirmed. RC18 remains the latest confirmed Preview artifact.

## Confirmed defects addressed

RC20-B disabled update discovery but the old AppUpdateActivity and AppUpdateViewModel retained a direct DownloadManager completion/installer route. On the temporary hold, direct activity launch now finishes before registering the receiver, destruction handles an unregistered receiver, download initiation/completion, installer event, and browser/update actions check the hold. This is not a reimplementation of safe update installation. Before re-enabling, verify trusted endpoint, exact active download ID, successful status, candidate package/signature/version, and user confirmation. Extension updates remain unchanged.

About screen repository and user-manual links now refer to the fork and candidate branch guide; the header identifies hgwdwi and the export filename identifies tsubaki. Upstream acknowledgements remain in README. The candidate guide link is temporary and must be updated to a stable reviewed source if published; other inherited service/community links were not comprehensively audited.

Added scripts/audit_rc20_final_preflight.py and included it in the RC20 workflow. It checks eleven source guards/references and two link targets, and reports unresolved P0 cases. Static patterns do not prove runtime isolation or a full security audit.

## Final preflight disposition

- RC19 acceptance matrix: 40 cases, 31 P0 and 9 P1; all NOT_RUN in the evidence matrix. Partial CI evidence cannot satisfy complete device or migration acceptance.
- Production release: blocked pending exact candidate CI, trusted signer/installed version and upgrade, actual instrumentation/device tests, backup/restore and privacy acceptance, dependency and asset license review, and explicit publication approval.
- Preview: can be built for acceptance independently of promotion. F must freeze the final SHA, open the draft PR and verify actual workflow run/results. VersionName 1.2.0/versionCode 84 remain unchanged for this candidate. No signing secret, merge, tag, release, production APK or device install performed.
- Remaining limitations: full historical database migration, actual external service compatibility, logging/exported component security review, system backup transport, real-device performance and byte-identical rebuild, and full third-party notices are not verified.

The RC20 changes and final preflight are committed but RC20 Gradle/Android tests and CI have not yet run. Treat findings as source review, not runtime test results.
