# P9.8-C — layout lint triage

Original evidence: run 46329325051, artifact 15337906688, head 834019d. Review base 22d7568. These are historical diagnostic counts, not exact-head verification.

## Changes
- Three activity_main variants: use app:drawableTint alongside app:drawableStartCompat.
- Categories menu: both actions may move into overflow on constrained screens.
- Override edit menu: import may move into overflow; preserve the custom save action as always visible.
- Animated splash: remove redundant nested android namespace.

## Deferred with rationale
- VectorRaster (2): splash_icon 288dp square and tv_banner 320x180dp are intentional asset dimensions. Do not resize or replace before visual/performance verification.
- UselessParent (2): history widget row/grid wrappers provide transparent outer spacing distinct from the tinted inner body; preserve RemoteViews IDs and highlight geometry.
- UseCompoundDrawables (1): extension-store note icon is independently sized 18dp and top-aligned; the shared drawable is 24dp. A compound drawable is not visually equivalent without further work.
- InefficientWeight (1 hint): EPUB dictionary scroll area uses wrap_content plus weight in a wrap_content sheet. A zero height could collapse short definitions under some measure modes; verify sheet measurement before changing.

## Acceptance
Verify incognito icon in portrait, landscape and tablet layouts; category actions and tracker import in overflow on narrow displays; custom save always present; animated splash inflation and appearance. Re-run strict lint at exact head. No new suppressions or baselines. Deferred findings remain build blockers if strict lint reports them as errors.
