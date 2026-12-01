# RC21-F centralized appearance controls and acceptance

Appearance settings now contains the existing global palette chooser, coordinated preset picker and a new Wallpaper Center dialog. The latter selects exactly one of four existing storage scopes: online reader, EPUB/TXT, local shelf and online shelf. It previews, imports, removes and sets opacity using existing storage and preference keys; no image duplication or migration. Online shelf card opacity remains independently adjustable. Pending picker scope is retained in saved instance state, scope switching is disabled during I/O and picker activity, and cancel reloads the selected slot. EPUB changes advance existing revision. Other screens reload on their existing lifecycle; live cross-screen updates are not certified. Rendering preview uses app palette, not all actual reader overrides. Opacity remains bounded to 0–15%, card opacity to 85–100%; no unrestricted opacity, theme import/export or custom preset serialization. No image or reader data added to backups.

## Acceptance checklist (all device cases NOT_RUN)
- A01: select/import/replace/remove online reader image; restart; opacity zero restores base color; content and reading checkpoint unchanged.
- A02: native EPUB/TXT wallpaper in scroll and paged modes, zoom, theme change, chapter navigation; imported images and highlights preserved.
- A03: local shelf background, no change to manga covers or selection; zero/remove restores original background.
- A04: online shelf background, card alpha bounds and opaque fallback; sorting, filters, selection, source replacement unaffected.
- A05: all three new palette overlays, light/dark/system/AMOLED, both XML and Compose, active swatch and process restart.
- A06: preset palette-only vs opt-in layout; confirm/cancel, existing images/fonts/progress preserved.
- A07: central manager maps each scope to exact original settings; change via central manager and read in original settings; change via original settings and read in central manager.
- A08: picker cancellation, rotation/recreation, invalid image, oversize input, unsupported type, import interrupted, repeated replacement, storage exhaustion.
- A09: check actual device rendering, contrast, memory use and frame responsiveness; large font and small display.
- A10: exact commit build, strict Lint, unit tests, instrumentation compile, preview identity, certificate and checksums. Device instrumentation execution is separate.

Prior verified RC21-B artifact: run 46585523868, artifact 15457768202. E CI run 46594866763 had passed palette audit; Android tools installation was in progress when queried. Advancing branch may supersede previous run. Freeze final F after this document, inspect exact SHA workflow, fix actual failures only, then deliver APK. No production release, no merge. No claim of on-device acceptance.
