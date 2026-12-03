# RC43-V — Eviction crash-recovery matrix

## Scope

RC43-V builds on RC43-U's Android directory fsync implementation and adds deterministic recovery coverage for interrupted transactional eviction. The goal is to prove the recovery policy is idempotent across partial filesystem states, including a second failure during recovery.

## Recovery policy

- A transaction without a visible `COMMITTED` marker is uncommitted: restore every chapter directory still staged in the transaction, preserve chapters that never moved, and remove the transaction plus orphan temporary files.
- A transaction with a visible `COMMITTED` marker is committed: never restore its staged chapters; finish deleting any remaining victims, temporary files and marker, then remove the transaction.
- A failure while restoring an uncommitted transaction leaves the remaining staged directories in place so a later open can safely retry.
- If marker publication completed but syncing its parent directory failed, the visible marker is treated as committed by the current process; startup recovery resolves whichever marker state survived the interruption.

## New JVM regression matrix

- Empty transaction plus orphan temporary file.
- Partially staged uncommitted transaction while another victim remains visible.
- Committed transaction after one victim has already been deleted.
- Visible commit marker followed by a simulated transaction-directory fsync failure.
- A second directory-sync failure during rollback recovery, followed by a successful cold reopen.

Existing tests continue to cover ordinary rollback, multi-victim staging failure, commit-marker cleanup retry, quota protection, manifest integrity, source scoping and page verification.

## Android filesystem regression

Android 15 instrumentation creates a partially staged transaction on the app's real cache filesystem, cold-reopens the store and verifies that both chapter payloads remain readable and the transaction directory is removed.

## Validation

The RC43-V workflow runs the complete JVM suite, strict Android Preview lint, instrumentation compilation, Android 15 emulator recovery tests, exact-commit Preview APK build, SHA-256 provenance and diagnostics upload.

## Explicit limits

- Emulator tests validate Android filesystem and syscall behavior but cannot reproduce sudden physical flash-controller power loss.
- Physical iQOO Neo9 testing remains required for force-stop, reboot, background download, notification cancellation and airplane-mode reading.
- Keep PR #63 as a Draft child of RC43-U / PR #62; do not merge ahead of the parent RC43-T / RC43-S chain.
