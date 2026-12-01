# RC19-C — backup preflight and partial recovery

Restore review and restore application now share BackupPreflight.stageReviewed: copy provider bytes into owned private staging, compare the expected SHA-256 when supplied, then inspect the exact staged archive. Existing callers without a reviewed digest retain their behavior. RestoreService checks coroutine cancellation before transitioning to application. No change to archive format or native restore merge semantics.

ZIP preflight now cross-checks the central directory and fully consumed streaming entry's CRC, expanded size, compressed size and method, as well as exact entry names. This rejects archives with inconsistent metadata even if the local stream is independently readable. Existing path, case-insensitive duplicate, record shape, version, byte and entry limits remain. Valid stored/deflated fixtures are covered. No full semantic validation of every database record, cryptographic authenticity or encryption claim.

Added eight regression declarations:
- Four instrumentation tests: path-like and truncated ZIPs, mismatched central CRC, changed provider content after review, valid stored ZIP.
- Four JVM tests: provider interruption and owned-stage cleanup, thread interruption, simulated retry after shelf-only restore preserving local labels and bookmark identity, invalid bookmark batch preserves bytes.

Actual partial restore across shelf, bookmark and SharedPreferences stores remains non-transactional. Retry fixture exercises shelf and bookmarks independently, not full Android restore service or simulated process death. Existing online records win, while native restore has its own upsert semantics; do not assume all restores preserve existing values. Existing restore notification distinguishes cancellation before/after applying. No change to periodic retention or native restore order in this stage. No device, Gradle or instrumentation execution for RC19 yet; all matrix statuses remain NOT_RUN. Verify legacy and indexed real archives, all supported ZIP metadata on device, provider failures, process death, low storage, exact digest, checkpoint persistence and periodic publication/retention before promotion.

Upstream inspection: RC17 run 46563308594 completed successfully with nonexpired preview artifact 15447852203 for 94833fccf1b5084da530db6fd915b9b4eef349. RC16 passed instrumentation compilation and was packaging preview; RC18 JVM tests passed and lint was running. No downloaded artifact byte verification, actual instrumentation execution or device acceptance inferred from CI.

Next D: functional reader/library/source regression. No schema change, production signing, merge or release.
