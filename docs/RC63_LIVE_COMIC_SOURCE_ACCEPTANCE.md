# RC63 — Live comic source acceptance

## Purpose

This is a manual-assisted acceptance kit for the actual Android comic reader. It verifies that the exact Preview APK is installed, records the in-app source health-check stages, and requires a separate reader smoke test. It does not send source requests itself.

The in-app health check exercises search → chapters → page list → first image. It checks up to five selected sources sequentially. For adapters that use the shared image downloader, the health report may say RESOLVED_ONLY; that is partial health, not proof that the image rendered in the reader. The separate reader smoke test is therefore mandatory.

## Candidate gate

Use only the Preview artifact from the successful RC62 workflow run for the exact commit under test.

1. Download the complete artifact directory, not only the APK.
2. Keep COMMIT.txt and SHA256SUMS.txt beside the APK.
3. Verify the artifact commit and SHA-256 against the workflow artifact.
4. Do not substitute a debug APK or an older Preview APK.

The script verifies all three artifact records and compares the installed package's base APK digest before and after the test.

## Device preparation

- Enable USB debugging and authorize the computer.
- Connect one Android device, or pass -Serial.
- Use an unmetered network if possible.
- Confirm the chosen source is enabled and the test work is publicly readable or otherwise authorized.
- Do not enter an account password or share bearer tokens.
- Do not clear app data, uninstall the app, reboot the device, or share the evidence folder publicly.

## Run

From the repository root in Windows PowerShell 5.1 or PowerShell 7:

~~~powershell
Set-ExecutionPolicy -Scope Process Bypass -Force

.\scripts\rc63\Invoke-RC63-LiveComicSourceAcceptance.ps1 -ApkPath "E:\Downloads\rc62-preview\DropSauce-RC48-preview-db0ff58c0206.apk" -ExpectedSha256 "<64-character APK SHA-256>" -ExpectedCommit "db0ff58c02060be2a35cba2ea3d441df98442f62" -InstallApk -ReportJsonPath "E:\Downloads\RC63-health-report.json"
~~~

If the APK is already installed and its digest matches, omit -InstallApk. The default package is io.github.hgwdwi.tsubakireader.preview.

## Structured health report export

After the in-app health check finishes, tap **Copy health report JSON** below the report cards. Paste the clipboard contents into a local file, for example:

~~~text
E:\Downloads\RC63-health-report.json
~~~

The JSON includes only the source display name, overall status, stage names, stage outcomes and item counts. It intentionally excludes source IDs, URLs, query text, diagnostics and credentials.

Pass the file to the acceptance script with **-ReportJsonPath**. The script validates the schema, stage names, counts and recomputed overall status. It still asks you to manually confirm that the real reader opened a chapter, rendered an image, and navigated to the next and previous pages.

## In-app test

1. Open the comic source search screen.
2. Select between one and five enabled sources.
3. Use a public, non-account-restricted work title.
4. Run the in-app health check and wait for the report.
5. Tap **Copy health report JSON**, save it locally, and pass its path using **-ReportJsonPath**; manual stage entry remains available as a fallback.
6. For every source that reaches PASS or PARTIAL, open a result in the reader, open a chapter, confirm the image actually renders, and test next/previous page navigation.
7. Record FAIL or BLOCKED honestly. Do not convert an unresolved image URL into a successful image test.

The script stores only a SHA-256 hash of the search query. It does not store the query text, source URLs, screenshots, or raw logcat. Keep the evidence folder local because it includes the device serial and build fingerprint.

## Evidence and interpretation

The script writes:

- device-identity.json: model, Android version, SDK and build fingerprint
- package-before.txt / package-after.txt: installed package snapshots
- storage-before.txt / storage-after.txt: storage snapshots
- app-launch.txt: launch result
- acceptance-summary.json: imported or manually recorded source stages, reader smoke results, APK provenance and query hash

deviceSourceAcceptancePass=true means every selected source reached PASS or PARTIAL in the in-app health check and its actual reader smoke test was manually marked PASS. It does not mean every source in the catalogue is working.

releaseGatePass is deliberately always false. Full release readiness still requires wider source coverage, offline chapter verification, backup/restore acceptance, and review of the exact candidate.

## Safety properties

- Preview package only
- Exact artifact commit and SHA-256 required
- Installed APK digest checked before and after
- No app-data clearing, uninstall, reboot, or destructive storage operation
- No raw query, URLs, screenshots, tokens, or unredacted logcat in the report
- No source requests are sent by the script; network requests begin only when the operator runs the in-app health check
