# RC20-B — version, signing and safe update boundary

App identity remains io.github.hgwdwi.tsubakireader for production and io.github.hgwdwi.tsubakireader.preview for Preview; debug suffix .debug. Current versionName 1.2.0, versionCode 84. No version bump until actual installed/previous production version codes are known. Proposed policy: production increments versionCode strictly above the trusted prior production APK; choose release versionName at F only with user approval. Equal-code upgrades are permitted by the local verifier only with the explicit Preview exception. No downgrade flag, uninstall, clear-data operation, signing key creation or credential transfer.

The app updater in core/github/AppUpdateRepository.kt discovers releases using a resource-selected GitHub repository and selects an APK by content type, without an explicit fork package/signer gate in that discovery code. The exact resource endpoint was not located in the inspected files, and no verified fork production channel or certificate has been provided. Fail closed for now: isUpdateSupported returns false for all flavors; getAvailableVersions returns an empty list before any HTTP request; fetchUpdate also clears the available-update state and returns without fetching. This is intentional temporary removal of app update discovery, not a working replacement update channel. Extension updates are independent and unchanged. Re-enable only with reviewed fork release routing and independently verified package/signature/version checks at install, including all direct entry points. No claim that an upstream APK was actually installed.

## Read-only APK verification

scripts/verify_rc20_upgrade.py compares a candidate APK against an operator-supplied trusted prior or installed APK. Runs aapt dump badging and apksigner verify --print-certs; requires successful verification, exact expected application ID in both APKs, identical signer SHA-256 sets and a non-decreasing versionCode (strict increase for production). Reports SHA-256 of both files. No key material, ADB calls or device writes. Does not verify signer rotation lineage, split APK compatibility, Android version/ABI/storage, runtime upgrade or data retention; a metadata pass is not authorization to install. Do not use an upstream reference as trust anchor for this fork.

Example on Windows, using locally extracted exact-SHA preview artifacts signed with the same key:

```powershell
python scripts/verify_rc20_upgrade.py --candidate .\new-preview.apk --reference .\trusted-old-preview.apk --channel preview --allow-equal-preview-version --aapt "E:\Tools\Android\Sdk\build-tools\35.0.0\aapt.exe" --apksigner "E:\Tools\Android\Sdk\build-tools\35.0.0\apksigner.bat"
```

Use the actually installed SDK path; for production omit the equal-version option and set --channel production. If signer differs, stop; don't uninstall to bypass mismatch. Preview CI may generate independent debug signing keys. Compare installed APK if testing an in-place upgrade; metadata fixtures do not prove actual compatibility. No signing identity has been independently verified in B. Parser/policy self-test is provided for RC20 CI; no actual APK verification or device test yet.

Next C: replace upstream download/certificate presentation with fork-specific documentation, clear preview installation and backup limitations, acknowledgements and licenses. No main merge or public release.
