# RC43-U — Offline directory durability and transactional eviction

## Scope

RC43-U builds on RC43-T by explicitly syncing filesystem directory metadata around atomic renames and transaction cleanup. File contents were already synced before replacement; this phase extends persistence ordering to the directory entries that make the replacement visible after a sudden process or device interruption.

## Changes

- Add a directory-sync abstraction backed by Android `Os.open(O_RDONLY)` on a known directory path plus `Os.fsync` on the directory descriptor. Host-JVM unit tests inject a deterministic syncer because they do not run Android's libcore syscall bridge.
- Sync the parent when the offline-store root is first created, and sync the store root when a chapter directory is created or explicitly deleted.
- Sync the store root after creating a transaction directory.
- After each staged or restored chapter-directory rename, sync both the source and destination parent directories.
- Sync the transaction directory after publishing the commit marker.
- During committed cleanup, sync the transaction directory after deleting staged chapters and before removing the commit marker; sync again after marker removal and the store root after transaction-directory removal.
- Sync the containing directory after atomic manifest/page-file replacement.
- Treat a post-rename directory-sync failure as an uncertain-but-already-published atomic write. Do not delete the newly referenced page payload as if the manifest rename had not happened.
- If commit-marker publication completed but its directory sync failed, leave the transaction for committed cleanup rather than rolling back a transaction whose commit marker is already visible.

## Regression coverage

JVM tests cover:
- Exact directory-sync ordering across transaction creation, victim staging, commit-marker publication, committed cleanup and transaction removal.
- New store-root/chapter-directory creation and explicit chapter deletion sync the containing parent directory.
- An injected transaction-directory sync failure before commit rolls back the staged victim and preserves its page bytes.
- Existing rollback, interrupted-process recovery, cleanup retry, quota, manifest, source-scope and page-integrity tests remain in the full suite.

Android 15 instrumentation additionally performs a real LRU eviction through the default directory-sync implementation and verifies that the retained chapter remains readable and no transaction directory remains.

## Validation

The RC43-U workflow repeats the full JVM suite, strict Android Preview lint, instrumentation compilation, Android 15 emulator tests, exact-commit Preview APK build, SHA-256 provenance and diagnostic artifact upload.

## Explicit limits

- Directory fsync support is filesystem/platform dependent. If the active Android filesystem rejects directory syncing, the operation fails closed rather than silently claiming power-loss durability.
- Emulator tests validate the API/filesystem implementation but do not reproduce physical flash-controller power-loss behavior.
- Physical iQOO Neo9 testing remains required for force-stop, reboot, background download, notification cancellation and airplane-mode reading.

## Release gate

Keep PR #62 as a Draft child of PR #61. Do not merge until its CI passes and the parent RC43-T / RC43-S chain is reviewed. Do not claim physical-device acceptance before the exact Preview APK is tested on the target phone.
