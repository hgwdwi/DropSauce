# RC17-E — responsive calendar and accessibility

CalendarPresentation uses a grid only if available content width >= 348dp (seven 48dp targets plus six 2dp gaps) and font scale <= 1.3. Otherwise it exposes the full-width date selector with previous/next day actions and a scrollable list of elapsed dates; grid users can choose the list too. Future days are not selectable. The selected date and list preference are saveable; month/date changes reset the initial selection, and selection is validated against available dates. The selected duration has polite live-region semantics. The month navigation wraps instead of squeezing the month title. Existing daily aggregate and goal logic are unchanged. The grid uses 48dp cells with separate 2dp row spacing. Width/font thresholds are conservative design choices, not a substitute for measuring actual device rendering. Calendar list does not display heatmap intensity.

Label picker now exposes selection semantics even for all/unlabeled, retains its search on recomposition/recreation where saved state is available, and the global rename form can scroll. Existing local shelf heading accessibility semantics were already present; no duplicate mechanism added.

Static inspection: all 26 pre-existing statistics string references in ReadingCalendarCard retained; four new localized UI keys; all 30 references resolve in English, Simplified Chinese and Japanese. Added two JVM test declarations. The exact CalendarPresentation.kt blob eafba35446da45fb9f1e19567c4590115f0441c7 was compiled with standalone Kotlin/JVM; two independent boundary/date checks passed (not repository Gradle or JUnit execution). Full accessibility, TalkBack, device layout, large font, orientation and saved state acceptance remain pending.

## Upstream build results and repair

RC15 run 46560789706 succeeded through strict lint, JVM tests, instrumentation compilation, preview build and artifact upload. Artifact 15446481532 is present, not expired at inspection; contains the preview packaging output for bf76e322b3ea204e18d493f241452f04fdba451c. No device execution or downloaded APK inspection performed.

RC16 run 46561080930 passed audits, JVM and lint but failed Android test Kotlin compilation at CategoryMembershipEditorInstrumentedTest.kt lines 43 and 65: RoomDatabase does not match Closeable.use in this environment. Replaced both use blocks with explicit try/finally db.close() on RC16 e9218a63277a77874f0fa0a1ec216fc65c500333 and identical blob e04282b906042e3c04805f0001d4419814b49ef5 on RC17 ac95691587a5f3b71b6ae5ccffdb75b5c1299176. RC16 rerun not yet confirmed at repair time. No test suppression or skipped validation introduced. Compare upstream fixes before F.

No schema changes, new permissions, production release or main merge. Next F: static resource/layout/test audit, full exact-SHA CI, strict lint, instrumentation compile, preview artifact, device acceptance.
