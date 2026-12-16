# Tsubaki Reader Next candidate audit

This is an **offline release-readiness check**, not a build workflow or a publishing tool.
It lives outside `next/` so adding the audit does not restart the active Android acceptance workflows.

## Use

The collector uses an authenticated GitHub CLI and stores only selected workflows' metadata and **raw** artifact archives. No extension APK is installed, loaded, or executed. The offline audit can also consume an equivalent snapshot and archive directory collected by an authorised GitHub API client.

For P47 (PR #293), the exact candidate and run IDs were:

- Candidate branch head: `0735297ab1fa2838bce70efa550569ff1ec3634f`
- CI / Android 15: `49773697523`
- Android 16: `49773697561`

Run from the repository root:

~~~powershell
python release-tools/verify_reader_candidate.py collect --repo hgwdwi/DropSauce --head 0735297ab1fa2838bce70efa550569ff1ec3634f --ci-run 49773697523 --api36-run 49773697561 --artifact-dir .candidate-audit/artifacts --snapshot .candidate-audit/snapshot.json
python release-tools/verify_reader_candidate.py audit --snapshot .candidate-audit/snapshot.json --artifact-dir .candidate-audit/artifacts --report .candidate-audit/report.json
~~~

Replace all three head/run values when evaluating a different candidate. Use fresh first-attempt workflows rather than mixing artifacts from reruns; this conservative restriction can be revisited if per-attempt artifact provenance is added. The collector requires a working `gh api` connection, and archive hashes must match the digest returned by GitHub. Preserve the raw ZIPs, not newly zipped extracted files.

Interpret the audit status:

- `WAITING`: workflow, job or artifact is not ready; do not publish.
- `BLOCKED`: a required job, integrity check, or acceptance check failed; do not publish.
- `READY_DEBUG_CANDIDATE`: both complete matrices and exact build/extension artifact provenance match; the debug APK may be handed off for testing. This is **not** Play Store/production signing and does not automatically publish the APK.

Each successful audit checks:

1. Both runs are from the exact branch head/repository and expected workflow paths; all required jobs passed.
2. All five raw artifact ZIPs match GitHub's SHA-256 digests and originating run/head.
3. The debug build's manifest, package identity, v0.6.1/versionCode 14 and internal checksum match.
4. Actual GoDa and Copy20 static evidence proves pinned certificate, release hash and manifest checks passed, and verifies the archived extension bytes. No third-party code was executed.
5. Both matrices report all required exit codes zero, nine process-death cases, force-stop restoration, and P47's 20+ passing reader cases with all three performance records. API35 and API36 evidence must match the build checkout SHA and exact run IDs. Shenshi's pre-existing disabled-source `BLOCKED_EXTERNAL` exception is recorded, not represented as a site pass.

Offline unit tests:

~~~powershell
python release-tools/test_verify_reader_candidate.py
~~~

Offline metadata is trusted only when collected from the authenticated GitHub API; it is not a cryptographically signed attestation. A ready status does not prove third-party extensions are malware-free or imply a real-device performance improvement. Actual publication remains a separate decision.


## Upgrade continuity gate (P53)

Before telling users that a new APK can be installed over a previous one, run the
separate conservative preflight with official Android SDK Build Tools (`apksigner`
and `aapt` on PATH or explicitly supplied):

~~~powershell
python release-tools/verify_apk_upgrade.py --previous previous.apk --candidate candidate.apk
python release-tools/test_verify_apk_upgrade.py
~~~

`STATIC_UPGRADE_COMPATIBLE` only means package, verified signer set and version
code are compatible; a real-device upgrade and database/reading-history
regression test are still required. `BLOCKED_UPGRADE` or `BLOCKED_INSPECTION`
must not be described as an in-place upgrade. Certificate rotation is intentionally
not supported by this conservative check. The result is independent of
`READY_DEBUG_CANDIDATE`, which covers device acceptance rather than upgrades.

Actual P46/P47 evidence, independently checked against the archived APK bytes
and Android v2 signature digest: both have the same package and version code 14,
but the P46 signer SHA-256 is
`92dec5d1506bef72f81556ba32424893dfb0f26909a43f268b0ba04553784b0a`
and P47 is
`9d2264d46990de6e41919277c15f7c1f1663ccf3d32d333ab74139aea5443bac`.
Do not recommend uninstalling either without a verified backup/restore path.
The comparison used an independent v2 inspection because official Build Tools
were not locally available; the new CLI wrapper's parser and policy unit tests
do not replace an actual SDK tool run.

Future repeatable signed builds require a persistent private signing key held
outside the repository in protected credentials and a pinned public certificate
fingerprint. Do not commit or log private keys or passwords. Existing APKs
signed with different keys cannot be made interchangeable by the new gate.

## Persistent test identity (P54)

The **manual-only** workflow `.github/workflows/tsubaki-stable-test-signing.yml`
does not run on PRs, merge branches, upload GitHub Releases or publish to Play.
It consumes existing exact CI/API36 artifacts. The unprivileged audit job
requires complete release readiness and matches the candidate head and
tested checkout to commits reachable from the protected workflow ref. The
signing job runs only after the audit passes, under the protected
`tsubaki-test-signing` environment with the official SDK build tools.
The audit does not use the signing secrets. A PR synthetic merge checkout that
is not reachable from the protected branch is intentionally blocked; collect
fresh exact runs on trusted commits instead of bypassing this check.

Maintainer setup (never send private material in chat, source control, or logs):

- Establish a reviewed protected branch and a GitHub deployment environment
  restricted to that specific branch, with appropriate required reviewers.
  Review this workflow before enabling credentials. The manual workflow must
  exist on the default branch before dispatch.
- Create and preserve a dedicated **test-only** PKCS#12 signing key outside
  the repository, with a secure offline backup. Do not use a production/Play
  signing key here; the input APK remains debuggable.
- Populate environment secrets `TSUBAKI_TEST_KEYSTORE_B64` (base64-encoded
  PKCS#12), `TSUBAKI_TEST_STORE_PASSWORD`, `TSUBAKI_TEST_KEY_PASSWORD` and
  environment variables `TSUBAKI_TEST_KEY_ALIAS`,
  `TSUBAKI_TEST_SIGNER_SHA256` (64 hexadecimal SHA-256 certificate fingerprint).
  The GitHub secret size limit is respected by the wrapper; raw keystore must
  fit within 36 KiB and its encoded value within 48 KiB.
  Obtain and independently verify the fingerprint before storing the pin.
- Start the manual workflow with the exact candidate head and two completed
  workflow run IDs. No signing credentials are exposed to the audit or
  ordinary Android PR CI. The signing step uses a temporary 0600 keystore,
  passes passwords via environment references, verifies the old signature,
  package/version/debug status and new APK pin with official tooling, and
  exports only a verified APK and public provenance/checksum files.
- First stable-signed artifact is **not compatible with the old ephemeral
  debug keys**. There is no automatic migration, no uninstall, no release,
  and no claim of device acceptance on the re-signed artifact. Before any
  recommendation to install over a prior stable version, run
  `verify_apk_upgrade.py` and a real in-place upgrade test, including an
  application data integrity check.

Local verification:
~~~powershell
python release-tools/test_sign_verified_candidate.py
~~~

These tests exercise audit binding, archive tampering, missing credentials,
signer mismatch, output isolation and no-overwrite behavior via fixture
archives and mocked SDK processes. Real Android SDK signing and an actual
protected-environment dispatch are still required. Do not fake these checks
by emitting a success result when SDK tools or secrets are absent.

### Data migration quality gate for first stable installation

The existing `ReaderBackupManager` already provides a portable SHA-256-checked
backup of library entries, categories, reading mode and per-chapter manga
progress (including Mihon-source-linked library entries). Its unit tests
cover round-trip, legacy defaults, checksum rejection, and omission of
executable extensions. Source trust is deliberately reset; extensions are
not embedded. Downloads/offline image caches and extension binary/settings
are not promised by the portable format.

Before users are offered migration from a different signing identity, verify
on **disposable test devices**:
1. Seed a novel and a manga with favorite/category metadata, multiple chapter
   progress records (including a completed chapter), and non-default reader
   mode; export a backup using the old build.
2. Inspect/decode the saved backup and retain its bytes independently before
   changing the disposable installation.
3. Install the stable-key build into a clean disposable profile, restore the
   backup through the normal user-facing import flow, and compare all fields.
4. Ensure imported source trust is reset and missing extensions do not erase
   works/history. Confirm a malformed backup is rejected with no partial
   database mutation; confirm a saved backup can be imported twice without
   accidental duplication or loss.
5. On a subsequent stable-key build, use the upgrade preflight and actual
   in-place install; launch and compare stored progress and data after restart.

Report clean migration and in-place upgrade as separate evidence. Do not
instruct users to uninstall a live installation before backup/restore
compatibility has been verified.
