#!/usr/bin/env python3
"""Static contract audit for RC35's user-triggered same-origin source login."""

from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[1]


def read(path: str) -> str:
    target = ROOT / path
    if not target.is_file():
        raise SystemExit(f"missing required file: {path}")
    return target.read_text(encoding="utf-8")


login = read("app/src/main/kotlin/org/koitharu/kotatsu/legado/LegadoSourceLogin.kt")
preflight = read("app/src/main/kotlin/org/koitharu/kotatsu/legado/LegadoSourcePreflight.kt")
reader = read("app/src/main/kotlin/org/koitharu/kotatsu/legado/LegadoHttpReader.kt")
dialog = read("app/src/main/kotlin/org/koitharu/kotatsu/legado/LegadoSourcesDialog.kt")

script_fields = re.search(r"private val scriptFields = setOf\((.*?)\)", preflight, re.S)
if not script_fields:
    raise SystemExit("scriptFields declaration not found")
blocked = script_fields.group(1)
if '"loginUrl"' in blocked:
    raise SystemExit("loginUrl must not be treated as executable script")
for field in ('"loginUi"', '"loginCheckJs"', '"jsLib"'):
    if field not in blocked:
        raise SystemExit(f"unsupported login/script field is no longer blocked: {field}")

contracts = {
    "same-origin URL validation": "LegadoRedirectPolicy.isSameOrigin(origin, it)" in login,
    "loginUrl preflight validation": 'LegadoSourceLogin.resolve(url, item.string("loginUrl"))' in preflight,
    "explicit in-app browser action": "AppRouter.browserIntent(requireContext(), url.toString(), null, source.name)" in dialog,
    "browser result cookie flush": "CookieManager.getInstance().flush()" in dialog,
    "WebView cookie jar": "AndroidCookieJar()" in reader,
    "source cookie clear path": "webViewJar.removeCookies(origin, null)" in reader,
    "legacy source cookie clear": "requireNotNull(sourceCookieJar).clear()" in reader,
}
for label, ok in contracts.items():
    if not ok:
        raise SystemExit(f"missing RC35 contract: {label}")

resource_paths = (
    "app/src/main/res/values/tsubaki_strings.xml",
    "app/src/main/res/values-zh-rCN/tsubaki_strings.xml",
    "app/src/main/res/values-ja/tsubaki_strings.xml",
)
keys = (
    "tsubaki_legado_login",
    "tsubaki_legado_login_notice",
    "tsubaki_legado_login_returned",
)
for path in resource_paths:
    xml = read(path)
    for key in keys:
        count = len(re.findall(rf'<string name="{re.escape(key)}">', xml))
        if count != 1:
            raise SystemExit(f"{path}: expected exactly one {key}, found {count}")

personal_pack = ROOT / "app/src/main/assets/legado/novel-source-pack.json"
if personal_pack.exists():
    raise SystemExit("personal source export must not be bundled in public source")

print("RC35_WEBVIEW_LOGIN_AUDIT=PASS")
print(f"LOCALIZED_RESOURCES={len(resource_paths)}")
print(f"CONTRACTS={len(contracts)}")
