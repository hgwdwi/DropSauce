# RC48 — Physical-device backup and restore acceptance

## Purpose

Validate the portable offline-comic ZIP backup and restore flow on a real Android device. The automated Android 15 instrumentation test validates the store API; this protocol validates the Storage Access Framework (SAF), actual reader UI, and offline reopen behavior.

## Exact APK provenance

Use only the Preview APK produced by the RC48 CI run for the exact candidate commit. Keep the APK, `COMMIT.txt`, and `SHA256SUMS.txt` together in one extracted directory.

Before installing:
- Compare the APK SHA-256 with the matching entry in `SHA256SUMS.txt`.
- Confirm `COMMIT.txt` equals the candidate SHA recorded by the workflow.
- Do not use an APK from another commit or an older Preview run.

## Preparation

1. Enable USB debugging and authorize the Windows host.
2. Connect the iQOO Neo9. Disconnect other Android devices, or pass `-Serial`.
3. Use a stable Wi-Fi connection and ensure adequate free storage.
4. Have at least one comic source configured and one work with at least two chapters available.
5. Download at least one chapter to the offline comic library.
6. Open the chapter, move away from page 1, and let the reader save a non-first-page resume position.

## Run the guarded acceptance script

From the repository root in Windows PowerShell 5.1 or PowerShell 7. Keep these three files together in `scripts/rc48/`:
- `Invoke-RC48-ComicBackupRestoreAcceptance.ps1`
- `ComicBackupArchiveValidator.ps1`
- `ComicAcceptanceEvidence.ps1`

The acceptance script dot-sources the validator from its own directory. If downloading the scripts individually instead of cloning the repository, download all three files into the same folder.


```powershell
$apk = (Resolve-Path ".\path\to\app-preview.apk").Path
$sha = "<APK SHA-256 from SHA256SUMS.txt>"
$commit = "<full 40-character RC48 candidate SHA>"

powershell.exe -NoProfile -ExecutionPolicy Bypass -File ".\scripts\rc48\Invoke-RC48-ComicBackupRestoreAcceptance.ps1" `
  -ApkPath $apk `
  -ExpectedSha256 $sha `
  -ExpectedCommit $commit `
  -InstallApk
```

The script checks the APK hash before touching the device. `COMMIT.txt` beside the APK is required and must match the mandatory `-ExpectedCommit`. The script also reads the actual installed universal Preview base APK via ADB before and after the test and compares its SHA-256; inaccessible or split APK layouts are blocked. It requires exactly one authorized ADB device unless `-Serial` is supplied.

## Backup phase

When prompted:

1. Confirm the downloaded chapter and saved reading position are visible in the app.
2. Use the app's Backup action.
3. In the Android SAF picker, save to the unique filename under Downloads printed by the script.
4. Type `BACKUP-SAVED` only after the file picker reports success.

The script pulls the ZIP to the host and runs the independent `ComicBackupArchiveValidator.ps1` preflight and rechecks the device ZIP by reading a second copy without overwriting it. The validator checks root/chapter manifest versions and metadata, exact ZIP-entry-to-manifest correspondence, duplicate and unreferenced entries, page indexes, payload lengths, each page's content SHA-256, JPEG/PNG signatures, and archive/chapter/storage size limits. It uses the Android store's actual filename convention: the page filename contains the payload-content SHA-256, while the manifest separately records the source-page URL hash.

The validator is covered by ten generated ZIP fixtures on both Windows PowerShell 5.1 and PowerShell 7. Fixtures include a valid Android-format archive, an incomplete chapter with zero downloaded pages, a same-length tampered page, missing payload and manifest, duplicate ZIP entries, unreferenced page entries, invalid image signatures, oversized page metadata, and an unsupported backup version.

## Restore on the same installation

The default run does not erase app data. Use this mode first:

1. Choose Restore in the app.
2. Select the unique ZIP filename printed by the script.
3. Confirm the imported and skipped chapter totals.
4. Verify the restored chapter opens, page order is correct, and the saved reading position is retained.
5. Enable airplane mode and open the restored chapter again.
6. Enter PASS / FAIL / BLOCKED for restore metadata and offline reading when prompted.

Restoring into the same installation should skip already-existing chapter IDs rather than overwrite them.

## Cleared-data restore (destructive, not a reinstall)

Only run this after the backup ZIP has been pulled to the host and its SHA-256 has been recorded.

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File ".\scripts\rc48\Invoke-RC48-ComicBackupRestoreAcceptance.ps1" `
  -ApkPath $apk `
  -ExpectedSha256 $sha `
  -ExpectedCommit $commit `
  -TestFreshInstall
```

This mode requires typing the exact confirmation `CLEAR-APP-DATA` before issuing `adb shell pm clear`. It erases all app-private data for the Preview package, including source configuration and offline cache. The backup ZIP is retained outside app-private storage and independently verified on the host and device. Back up other app-private data separately; a comic backup does not preserve everything. Do not run this mode if there is any data on the device that has not been backed up.

After the app launches again:
- Use Restore and select the ZIP from Downloads.
- Verify imported chapter totals.
- Open the restored chapter and check page order and resume position.
- Enable airplane mode and verify pages still open without the source or network.

## Evidence and release gate

The script writes a timestamped evidence directory with:
- Device model, manufacturer, Android release, SDK and build fingerprint
- Exact APK SHA-256 and expected commit
- Backup ZIP SHA-256, byte size, entry count, chapter count, verified page count and payload byte total
- Package and storage snapshots before and after
- Filtered comic backup/restore logcat
- Operator-entered acceptance results

The script never auto-marks a test PASS. A successful script exit is not proof that the reader UI or offline page integrity passed.

A full physical-device release decision requires separately reviewed evidence. The script records `sameInstallationPass` and `clearedDataRestorePass` independently, and deliberately leaves `crossDeviceRestorePass` and `releaseGatePass` false. Required evidence includes:
- APK provenance is exact and verified.
- Backup ZIP is created through SAF and passes archive structure checks.
- Restore completes and imported/skipped totals are plausible.
- The chapter opens with correct page order.
- Resume position is preserved.
- The restored chapter opens with airplane mode enabled.
- Cleared-data restore, and separate actual reinstall and cross-device evidence before claiming those forms of portability.

Review evidence for personal information before sharing. Keep the backup ZIP private because it contains the user's offline reading content.

## RC49 regression checks

Run `scripts/rc48/Test-RC49ComicAcceptanceEvidence.ps1` on Windows PowerShell 5.1 and PowerShell 7. It tests exact APK path selection, hash mismatches, and separate restore acceptance gates without connecting to a phone. The existing ZIP fixture suite remains required. The installed APK hash check is still subject to actual device access and is not proven by these fixtures.
