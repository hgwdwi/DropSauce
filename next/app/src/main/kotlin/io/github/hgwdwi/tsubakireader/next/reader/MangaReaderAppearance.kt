package io.github.hgwdwi.tsubakireader.next.reader

enum class MangaReaderBackground(val label: String) {
    BLACK("纯黑"),
    GRAY("深灰"),
    WHITE("纯白"),
}

/** Window-only brightness: do not write Android's global brightness setting. */
internal fun normalizeReaderBrightness(value: Float): Float =
    if (value.isFinite()) value.coerceIn(0.05f, 1f) else 0.5f

enum class MangaReaderImageFit(val label: String) {
    SCREEN("适应屏幕"),
    WIDTH("适应宽度"),
    ORIGINAL("不放大小图"),
}

/** Target image size in viewport pixels, before optional manual zoom. */
internal fun readerImageScale(
    fit: MangaReaderImageFit,
    imageWidth: Int,
    imageHeight: Int,
    viewportWidth: Float,
    viewportHeight: Float,
): Float {
    require(imageWidth > 0 && imageHeight > 0)
    if (!viewportWidth.isFinite() || !viewportHeight.isFinite() ||
        viewportWidth <= 0f || viewportHeight <= 0f) return 1f
    val widthScale = viewportWidth / imageWidth
    val heightScale = viewportHeight / imageHeight
    val screenScale = minOf(widthScale, heightScale)
    return when (fit) {
        MangaReaderImageFit.SCREEN -> screenScale
        MangaReaderImageFit.WIDTH -> widthScale
        MangaReaderImageFit.ORIGINAL -> minOf(1f, screenScale)
    }
}
