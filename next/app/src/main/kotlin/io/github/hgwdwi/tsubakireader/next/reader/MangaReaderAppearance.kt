package io.github.hgwdwi.tsubakireader.next.reader

enum class MangaReaderBackground(val label: String) {
    BLACK("纯黑"),
    GRAY("深灰"),
    WHITE("纯白"),
}

/** Window-only brightness: do not write Android's global brightness setting. */
internal fun normalizeReaderBrightness(value: Float): Float =
    if (value.isFinite()) value.coerceIn(0.05f, 1f) else 0.5f
