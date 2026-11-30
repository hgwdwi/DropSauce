# RC12-C — TXT decoding and preview

The decoder now reports the actual charset, Unicode BOM precedence and automatic GB18030 fallback. Auto behavior remains strict UTF-8 then GB18030; ambiguous legacy Japanese encodings must be explicitly chosen. UTF-32 BOM is rejected instead of being misidentified as UTF-16. Existing explicit Shift_JIS and Windows-31J choices remain available.

Chapter detection adds spaced CJK chapter numbers and full-width English numbers with Chapter/Part/Volume separators, while preserving existing segmentation, preface, long-section and surrogate-pair behavior. Detection remains heuristic.

The file review flow previews the first selected TXT after charset choice, using the actual full-file decoder and chapter splitter on IO with the existing 32 MiB input limit. It retains only up to eight section titles and a 1200 UTF-16-unit sample without splitting a surrogate pair. The user can change encoding or confirm import; decoding failure returns to encoding selection or the file review. A shared encoding setting still applies to selected TXT files, and the folder-import path does not preview. Other selected documents are not validated by this preview; the file provider may change between preview and import. No source file is modified.

Four new JVM test declarations and seven localized keys. Device tests and Gradle execution pending. Test BOM precedence, fallback, explicit Japanese encodings, invalid/oversized documents, chapter detection, sample bounds, multi-file confirmation and cancellation.
