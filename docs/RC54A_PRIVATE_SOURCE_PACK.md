# RC54-A private source pack build

Use an isolated, disposable, clean checkout and authorized local Legado exports.
No export is committed or uploaded. The helper merges exact URLs (last input
wins) and preserves rule objects. It only validates JSON structure and limits;
the Android production preflight remains the authority on rule compatibility.
The existing first-open source manager seeding keeps user edits and disables
unsupported entries. It does not seed at process startup, reinstall deleted
sources, or install manga APK extensions.

Run from Windows PowerShell with Python and the project's configured Android
SDK/JDK:

```powershell
python .\scripts\rc54\build_private_preview.py --repo . --source "E:\Private\bookSource.json" "E:\Private\WikisourceV2.json" --output "E:\Private\DropSauce-private-build" --expected-commit (git rev-parse HEAD) --confirm-private
```

Use a fresh output directory. The private APK and report must not be shared.
Gradle may download dependencies. The helper cleans app build intermediates
before and after packaging; if interrupted or cleanup fails, delete the private
asset and use a fresh checkout before any public build. Output hashes are not a
signature verification. On device, open the novel source manager, record seeded,
existing and disabled counts, restart and verify no duplicates. A prior v1
seed marker prevents a second automatic import; use the explicit import UI for
updates. No live site or extension reading is established by this build.

The public CI tests only synthetic input and rejects a private pack before the
public Preview build.
