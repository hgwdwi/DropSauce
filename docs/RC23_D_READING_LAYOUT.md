# RC23-D reading layout

Online novel reader: visual first-line indent 0/1/2 em using AnnotatedString paragraph styles, skips blank and already-indented paragraphs and known continuation blocks. Original text and anchors are unchanged. A centered maximum-width column (full width / 480 / 600 / 720 dp) constrains text and illustrations without changing wall backgrounds or control layout. The new preferences are independent and default to the old appearance.

Native EPUB/TXT reader: user-styled vertical scroll mode only, first-line LeadingMarginSpan without changing source text or offsets. Existing leading margin spans and manual whitespace are preserved; publisher style and paged mode are not overridden. Setting changes reuse existing locator/reflow pipeline. The control is disabled in paged mode and when publisher style is active. Native column width is not added in this phase; existing margins remain available.

Three new JVM tests cover paragraph range boundaries, continued blocks and normalization. No new text-content migration. CI and actual layout, selection, bookmark/TTS locator, font scaling, bidirectional text and foldable device checks pending. RC22 theme export does not yet capture these new settings. No production release.
