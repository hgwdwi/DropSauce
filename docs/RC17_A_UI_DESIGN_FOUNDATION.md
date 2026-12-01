# RC17-A — interface audit and shared design foundation

Base RC16 candidate: 16df2ca365d47b2882a02ec3781db0dc4b33913c. RC15 repair CI run 46560789706 and RC16 CI run 46561080930 were in progress at inspection. RC16 resource and declaration audits passed, unit tests were running. Reconcile later upstream repairs before freezing RC17.

## Source audit (not a visual/device inspection)
- MainActivity already owns navigation, adaptive foldable behavior, search, app bar, FAB and insets. Keep existing navigation, not a parallel homepage.
- Existing XML Base.Theme.Kotatsu uses Material 3 DayNight, semantic color roles, shared typography and small/medium/large shapes. ComposeAlertDialogFragment already wraps dialogs in DropSauceTheme; ExpressiveDialog.kt supplies expressive card, scroll and action infrastructure. Keep user theme selection and reader-specific page colors.
- Local shelf header uses XML controls, while smart online shelf, label dialogs and reading stats use Compose. Cross-surface headings and spacing were inconsistent. Long chip rows, filter visibility, narrow screens, large text and calendar touch targets need device checks.
- A adds five shared dimensions, reusing margin_small/list_spacing_large/margin_normal for 8/12/16dp and defining 4dp compact spacing and 48dp touch target. LibrarySectionHeader uses titleMedium, semantic onSurface/onSurfaceVariant roles and a heading semantic. Integrated into smart shelf and reading calendar; XML local header now uses matching dimensions and titleMedium. No new palette or user setting. Static reference audit across all four files verifies all five dimensions exist and are used. No visual screenshot or Android build verified in A.

## Phases
A: source audit, shared spacing and accessible heading foundation.
B: refine library entry hierarchy and adaptive local/online shelf controls, progressive disclosure of smart and label filters, preserve batch selection and existing search routing.
C: reader chrome and settings: consistency across online novel, native EPUB and comic readers; preserve reading gestures, pagination and current chapter state; avoid forcing page colors to follow app theme.
D: theme and appearance: audit actual Compose/XML theme bridge and existing settings; unify semantic roles, contrast and preview without duplicating settings or changing defaults without evidence.
E: accessibility and responsive layouts: font scales, 320dp/landscape/foldable, calendar accessible alternatives, TalkBack, focus, navigation/insets and state restoration. Check device screenshots, no fabricated visuals.
F: exact-SHA verification workflow, static resource gates, full unit tests, strict lint, instrumentation compile, preview artifact and manual device acceptance.

Design rules: primary action is clear; secondary actions use tonal/outlined/text hierarchy; status is not encoded by color alone; no fixed-height text clipping; at least 48dp targets where layout allows, with accessible alternatives for compact dense grids. Prefer existing semantic color scheme and shared shapes, avoid hard-coded palette or unnecessary animation. No TTS, schema migration, new permissions, main merge or release.
