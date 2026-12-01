# RC20 device acceptance handoff (round 1)

Frozen candidate: 0722dc050d0163518720092a648e03f6fcab3d0b. This QA branch is not the candidate; do not substitute its SHA for the APK commit. No changes to the frozen candidate, no new product version, no merge or publication.

At inspection RC19 run 46567229233 passed JVM, both exact-method gates, strict lint and Android instrumentation compilation; preview assembly was in progress. RC20 run 46569239217 passed the RC20 static audits and metadata-policy fixture step; JVM was running. No RC20 artifact yet confirmed.

## Local preparation (Windows, after exact artifact becomes available)

Clone this QA branch into a separate directory or download its source. Extract the RC20 artifact to a dedicated directory, then run (substitute actual SDK and paths):

```powershell
python scripts/prepare_rc20_device_acceptance.py --bundle "E:\QA\RC20\artifact" --out "E:\QA\RC20\evidence" --aapt "E:\Tools\Android\Sdk\build-tools\35.0.0\aapt.exe" --apksigner "E:\Tools\Android\Sdk\build-tools\35.0.0\apksigner.bat"
python scripts/generate_rc20_import_fixtures.py --out "E:\QA\RC20\fixtures"
```

The first script checks the exact four manifest entries, file hashes, candidate commit, actual APK package/version/signature metadata against the bundle report, and creates a separate 40-case worksheet with all statuses NOT_RUN. It does not establish independently trusted production signing, verify the GitHub download provenance itself, or install. The second creates six original local import fixtures (two-chapter EPUB, UTF-8/GB18030/Shift_JIS TXT, three-page CBZ, two-page PDF) and hashes. No external books or credentials. Neither script has been executed at this stage.

## Acceptance order

1. Verify the extracted artifact and trusted prior APK if testing upgrade. If signatures differ, stop; never uninstall a real-data installation to bypass a mismatch. Prefer a separate test profile/device and disposable library. No ADB writes are performed by these scripts.
2. RD-01: import the EPUB and all three TXT fixtures, verify encoding, navigation, search, restart position and that original hashes remain unchanged. RD-02: verify CBZ page order by stripe counts, PDF page order by visible labels, direction and restored page. Record device/model/OS and candidate commit, with fixture-only screenshots.
3. Build and actually run the matching Android instrumentation tests on an isolated test app. CI compilation is not execution. UP-03 synthetic V39 fixture does not prove an authentic historical schema. BK-04 uses Android ZIP preflight tests in part although its matrix method is JVM; record the discrepancy rather than marking PASS without reviewing the method/evidence requirement.
4. Test online reading only with trusted fixtures or a controlled test server; do not upload personal book sources, credentials or reading records. Exercise cache-only, source change, labels, backup/retry, stats and privacy separately.
5. Preserve individual evidence references, exact candidate commit and method. The existing RC19 audit script can read the separate worksheet with --matrix and --candidate, but structural validation is not proof of evidence authenticity. No automatic PASS assignment. All 31 P0 must be reviewed; production authorization and license/signature/upgrade gates remain independent.

Scripts are declared, not tested against a real APK or device. If CI finds a defect, repair the originating branch and update the pinned QA candidate only after the replacement exact SHA is frozen; do not reuse evidence from another binary.
