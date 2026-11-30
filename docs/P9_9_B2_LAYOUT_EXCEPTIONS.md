# P9.9-B2 — narrowly scoped layout lint exceptions

Evidence: exact-head run 46333977646, head 28ce34f, artifact 15339083921. Parsed XML contains 13 errors, of which six are the design/performance diagnostics below. No runtime defect was established by those six diagnostics.

| Resource | Rule | Reason for preserving implementation |
| --- | --- | --- |
| splash_icon.xml | VectorRaster | 288dp intrinsic size and theme-derived colors preserve the static splash asset; shrinking or rasterizing may change its appearance. |
| tv_banner.xml | VectorRaster | 320x180 TV launcher banner, not a small icon. Raster conversion needs separate image comparison. |
| item_extension_store_note.xml | UseCompoundDrawables | Independently sized 18dp icon, top-aligned to potentially multiline copy. Compound drawable is not visually equivalent without further work. |
| sheet_epub_dictionary.xml | InefficientWeight | wrap_content plus weight retains content-driven height while allowing the definition area to shrink; switching to 0dp needs measurement testing. |
| item_widget_history.xml | UselessParent | Transparent outer gap and separately tinted row body; preserve RemoteViews hierarchy and target IDs. |
| item_widget_history_grid.xml | UselessParent | Transparent tile gap and inner tinted body; preserve RemoteViews hierarchy and target IDs. |

Decision: add six local tools:ignore annotations on the exact affected elements/rules. This supersedes the earlier decision to defer those six diagnostics without suppression. These are documented exceptions, not runtime fixes or proof of performance. No global rule disable, severity change, baseline or WebView suppression. XML layout attributes, resource dimensions, IDs, vector paths and app code remain unchanged. The two version diagnostics and five WebView diagnostics remain subject to exact-head CI.

Release verification: compare splash light/dark, TV banner, widget row/grid spacing and theme tint, multiline store notes, short/long dictionary entries in portrait/landscape, and large-font layouts on device. Reassess the exceptions if actual measurement or rendering regressions are observed. Future generated splash assets must preserve the local exception or explicitly revisit it.
