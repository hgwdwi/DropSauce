# RC52-D physical comic acceptance protocol

The RC48 Windows archive validator now accepts static WebP and rejects animated, truncated and mismatched containers using the same RIFF structure policy as the Android application. Existing JPEG/PNG validation and size/hash/path guards remain. Four new ZIP fixtures complement the original ten. Windows PowerShell 5.1 and PowerShell 7 CI run independently. No claim of pixel decoding by the host validator.

## Exact candidate gate

Download the Preview artifact from a successful workflow run for the exact RC52-D commit. Preserve COMMIT.txt and SHA256SUMS.txt. Do not substitute an older APK. Use scripts/rc48/Invoke-RC48-ComicBackupRestoreAcceptance.ps1 with -ApkPath, -ExpectedSha256, -ExpectedCommit and optional -InstallApk. The existing guard checks the actual installed Preview APK before/after. Default run never clears app data. Do not use the destructive mode for this acceptance.

## Manual stages (record PASS / FAIL / BLOCKED separately)

1. Repository refresh: record the date, catalog result and installed/loaded count separately.
2. Trusted comic extension: install with normal Android consent, verify extension load, run developer diagnostics and open one public or authorized work in native reader. Record search/details/pages/image separately.
3. Custom CSS source: open a configured authorized chapter; verify JPEG/PNG/WebP when available, fast navigation, no stale page.
4. Network loss: leave an uncached page, manually disable network, confirm cached pages still open and uncached page fails without repeated requests.
5. Reconnect: restore connectivity and confirm the current failed transient page recovers without changing its position. Do not mark native automatic reconnect as passed by custom reader evidence.
6. Offline download: finish a chapter and reopen it with airplane mode enabled, verify ordering.
7. Resume: close and reopen after a verified non-first page; test process restart separately.
8. Backup and restore: run existing guarded RC48 script; record exact APK SHA and independent archive validation. Include a static WebP page if available. Verify CBZ page ordering and file types.
9. Review crash or ANR behavior, record reproducible steps. Avoid raw URLs, credentials, screenshots of private content, or sharing the actual backup archive.

No connected handset or live source results are available here. All manual stages remain BLOCKED until actual execution. A script exit or synthetic fixture pass never proves physical-device acceptance. No release gate pass may be inferred.
