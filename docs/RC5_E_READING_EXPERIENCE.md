# RC5-E reading experience

Status: code and tests committed, execution pending.

- Global online reader preferences: font 12–36 sp, line height 120–220%, block spacing 0–24 dp, margins 8–40 dp, default/serif/sans/monospace system families. Actual CJK glyphs depend on platform fallback. No font import.
- Four themes: follow app, paper, night, OLED black. Immersive mode hides most reader controls; explicit Show controls restores them. System bars are not force-hidden.
- Full directory search by 1-based chapter number or case-insensitive title. Cached-only restrictions remain.
- Position indicator uses first visible block index, not elapsed time or whole-book progress; single-block chapter displays 100%. Not an exact fraction of rendered pixels.
- Progress now stores optional block index with text offset; older records remain compatible. The index is trusted only when the current block has the same text offset. This distinguishes consecutive illustrations in unchanged content, but not a changed image with the same anchor. Position remains block-granular, not line-exact.
- Full-window image preview supports bounded 1–4x pinch zoom and panning with reset; uses the existing sampled bitmap, not original resolution.
- Three-language resources. No change to offline EPUB/CBZ reader settings.
- Regression coverage: preference persistence and normalization, block-index restore and stale-index fallback, existing progress roundtrip updated. A cache parser labeled-return fix was included after source review.

## Manual acceptance
Verify each setting survives closing/reopening, CJK text remains readable, theme contrast and system font scaling, immersion recovery, chapter search beyond 200, scrolling and rotation preserve anchor, consecutive-image position restoration, zoom/pan/reset, offline restrictions and previous/next. Check talkback/focus, large font and landscape behavior. Run RC5 workflow on exact SHA, Android instrumentation, then produce a gated preview artifact in RC5-F. No Android CI or device pass claimed here.
