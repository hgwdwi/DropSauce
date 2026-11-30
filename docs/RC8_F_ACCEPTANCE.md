# RC8-F — acceptance

Base RC7: 9e6fe4247a0d1df318b04bcca60bd1b75f582062. This candidate is independently built; reconcile any subsequent upstream RC7 fixes before final acceptance.

Automated gates: exact SHA checkout; strict Chinese localization, online reader resource audit and RC8 library resource audit; full JVM tests (four new RC8 test declarations); strict preview Lint; instrumentation compile; shrink-enabled preview APK and SHA256SUMS/COMMIT artifacts. Reports and APK retained 14 days. No public release or merge.

Device gates (not yet run):
- Local All/Comics/Novels filters, search, advanced filters, sorting, import, multi-select deletion; no online item enters local file operations.
- Online overview counts, empty/unavailable state, recent available checkpoint, refresh on returning from reader/source manager, background during asynchronous resume.
- Navigate shelf and sources in both directions, restored dialogs, rapid taps, source update, empty library.
- Scoped query draft recreation, local and online query independence, online metadata-only query, reset filters and pagination.
- Compact wrapping controls at 320dp, landscape and large text, TalkBack headings, filter expanded-state restoration, book action menus.
- Cancel/confirm removal, stale entry rejected, checkpoints and cache unchanged; regression of alternate source search, RC7 batch/JSONPath/pagination and RC5 reader.
- Install preview over compatible RC7 signing key; no forced uninstall or data reset.

No mixed grid or automatic progress migration. Device runtime and real-source compatibility remain unverified. RC8 may be followed by independent development while CI runs, but a failed candidate is never promoted.
