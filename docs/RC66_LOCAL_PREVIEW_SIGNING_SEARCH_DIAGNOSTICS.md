# RC66 — localized search diagnostics and stable local Preview signing

Search result rows now use the same typed, localized failure messages as the existing diagnostics dialog for remote sources. Local result errors retain the existing presentation. Japanese translations are added; existing Simplified/Traditional Chinese and English resources are reused.

CI Preview builds may be signed by a fresh runner debug key. RC66 records the public signer certificate metadata alongside the artifact and checksum manifest. For reproducible *installation identity*, an operator can re-sign a verified CI APK locally with a dedicated persistent key. The original CI artifact remains unchanged. The output is explicitly marked LOCAL_DERIVED_PREVIEW, with distinct SHA-256, source commit, public certificate digests, and optional reference upgrade check. The helper never installs/uninstalls/clears an app, creates a key, accepts a password argument, or sends private key material anywhere. It does not modify production signing.

## One-time local key setup (operator action only)

In a private directory outside source control, use JDK keytool to generate a dedicated Preview key. Back up the key securely. Choose a strong password when prompted; never paste it into chat or commit it.

```powershell
keytool -genkeypair -keystore E:\PrivateKeys\DropSauce-Preview.p12 -storetype PKCS12 -alias dropsauce-preview -keyalg RSA -keysize 3072 -validity 10000
keytool -list -v -keystore E:\PrivateKeys\DropSauce-Preview.p12 -alias dropsauce-preview
```

The directory must already exist and the keystore must be new. Record the public certificate SHA256 fingerprint. A previous APK signed by an unrelated key cannot be upgraded in place; back up and validate app data before considering a one-time Preview migration. Never uninstall as an automatic fallback.

## Local signing

Run scripts/sign_rc66_local_preview.py with --artifact (extracted exact CI artifact), --commit, --sha256 (independently verified original APK hash), --keystore, --alias, --expected-signer (public cert pin), --aapt, --apksigner, --out (new directory). Provide --reference for subsequent upgrades using a trusted prior locally signed or installed Preview APK; the script checks signer, package and non-decreasing version. The password is prompted by the SDK tool. Use installed Android SDK build-tools paths.

The derived APK is intentionally incompatible with exact-CI-hash acceptance scripts until a derived-provenance acceptance path is separately reviewed. Do not substitute a derived hash into an original-artifact report. No installation or live source test is implied. Fixture policy tests are included; actual Android SDK signing and handset migration are not yet verified. Goda SVG root cause remains unresolved.
