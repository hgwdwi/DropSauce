# RC19-D — functional regression boundaries

Two production edge-case repairs:
- OnlineNovelSession checks coroutine activity after loading content and before cache insertion and page publication. A non-cooperative loader returning after cancellation must not commit a new page or cache that result.
- ComicQuickNavigation initializes safely for zero/negative page count; first/last and jump cannot navigate without valid pages. Current-page label is clamped. Existing reader modes and callbacks unchanged.

Six new JVM declarations: one non-cooperative chapter cancellation/retry case; one empty/out-of-range comic initial page case; two ReaderLibraryIntegrationTest cases (local cached mixed content with two image anchors, foreign image/script exclusion, directory reordering, missing-cache navigation preserving page; disabled source excluded from resume and smart count while shelf stays intact); two ReadingCalendarIntegrationTest cases (online timer interval overlapping native intervals across local midnight, paged accumulation equals union and goal; discontinuous clock discards interval). No real source or network in these fixtures. They exercise production helper seams, not full UI or actual Android decoder, database/SharedPreferences or lifecycle acceptance. Native EPUB navigation, import, and full comic reader retain their prior regression tests; no replacement of their pipelines.

All six new tests are declared, not executed. Full manual matrix still requires local imports and original file retention, actual EPUB/CBZ/PDF support as available, real online source rules, offline no-network behavior, rapid navigation, bookmark restore, mixed cache errors, labels/category edits, reading stats/goal/widget, rotation, large fonts and TalkBack. Do not mark full device cases PASS on these JVM fixtures alone. No new data schema, permissions, TTS, main merge or production release.

Next E: privacy/security/stability regression and evidence boundary checks, then F exact candidate CI.
