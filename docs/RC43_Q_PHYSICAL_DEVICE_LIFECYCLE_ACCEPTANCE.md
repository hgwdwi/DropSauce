# RC43-Q — Physical Android lifecycle acceptance

## Purpose

Prepare repeatable device-side evidence for the comic batch downloader after RC43-O recovery hardening and RC43-P scheduler integration coverage.

This is a manual-assisted acceptance kit. The PowerShell script does not inspect private app databases, fabricate a job, or claim a test passed. The operator must start a real comic batch and confirm the visible app state.

## Candidate app

The default package is `io.github.hgwdwi.tsubakireader.preview`, matching the Gradle Preview application ID. Only test the exact Preview APK produced by the CI run whose SHA is recorded in its `COMMIT.txt` and `SHA256SUMS.txt`.

Do not use an older APK or the debug variant as release evidence.

## Preparation

1. Enable USB debugging and authorize the host.
2. Connect exactly one Android device, or pass `-Serial`.
3. Install the exact RC43 Preview APK and open it once.
4. Use an unmetered Wi-Fi connection and ensure storage is not low; the worker deliberately requires both conditions.
5. Confirm that the comic source is enabled and that the chosen work has chapters available.
6. Do not clear app data or uninstall the app between the test phases.

## Force-stop recovery

Run from the repository root in Windows PowerShell 5.1 or PowerShell 7:

```powershell
Set-ExecutionPolicy -Scope Process Bypass
.\scripts\rc43\Invoke-RC43Q-DeviceLifecycleAcceptance.ps1
```

The script pauses while the operator starts a real offline batch. It proceeds only after the operator types `ACTIVE`.

Acceptance criteria:

- The job is visible and progressing before force-stop.
- The app process is force-stopped without clearing package data.
- The app is relaunched.
- The durable job remains visible.
- WorkManager retains or recreates exactly one active request for that job.
- Progress does not regress and the same chapter is not downloaded into duplicate job entries.
- The foreground notification returns while the job is active.
- The notification cancel action stops that same job and the state becomes CANCELLED.

Record `PASS`, `FAIL`, or `BLOCKED` only after checking the app UI. If the source, network, storage, or device policy prevents a meaningful test, use `BLOCKED`.

## Reboot recovery

Reboot testing is opt-in because it restarts the connected phone. First complete the force-stop test, then run:

```powershell
.\scripts\rc43\Invoke-RC43Q-DeviceLifecycleAcceptance.ps1 -TestReboot
```

Start a second real batch when prompted. The script requires the exact confirmation `REBOOT-DEVICE` before issuing `adb reboot`. Keep USB connected, unlock the phone after boot, and inspect the job and notification after relaunch.

Acceptance criteria:

- The durable job survives device reboot.
- WorkManager resumes or re-enqueues the job after boot and app startup.
- Exactly one active request exists for the job.
- Progress remains monotonic.
- The notification is restored while work is active.
- The job can still be cancelled and the downloaded pages remain readable offline.

A reboot test marked PASS is still device/ROM-specific; repeat on each supported OEM/Android combination before broad release.

## Evidence collected

The script writes a timestamped evidence directory containing:

- Device model, manufacturer, Android release, SDK and build fingerprint
- Package dump and device-idle snapshot
- JobScheduler snapshots before and after recovery
- Activity-service and notification snapshots
- Filtered WorkManager/recovery logcat tags
- An operator-entered acceptance summary

Notification output is captured without `--noredact`, and logcat is tag-filtered to reduce unrelated personal data. Review all evidence before sharing it.

## Release gate

Do not mark RC43-Q PASS based only on a successful script exit. Require all of the following:

- Exact candidate SHA and APK SHA-256 verified
- Force-stop recovery passed
- Reboot recovery passed (or explicitly recorded as not run and release remains blocked)
- Notification cancellation passed
- At least one completed chapter opens with network disabled
- No duplicate active WorkManager request
- No data loss, corrupted pages, or progress regression

The WorkManager in-memory instrumentation tests from RC43-P are not substitutes for these physical-device tests.