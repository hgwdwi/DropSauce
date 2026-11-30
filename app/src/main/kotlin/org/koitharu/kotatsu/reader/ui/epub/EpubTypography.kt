package org.koitharu.kotatsu.reader.ui.epub

/** Values follow the existing EPUB settings units, not the online reader settings. */
internal data class EpubTypography(
    val fontSize: Int,
    val lineHeight: Int,
    val paragraphSpacing: Int,
    val horizontalPadding: Int,
    val letterSpacing: Int,
) {
    enum class Preset(val typography: EpubTypography) {
        COMPACT(EpubTypography(90, 140, -4, 12, 0)),
        BALANCED(EpubTypography(112, 160, 0, 20, 0)),
        LARGE(EpubTypography(150, 180, 4, 24, 2)),
    }

    companion object {
        fun letterSpacingEm(value: Int, publisherStyle: Boolean): Float =
            if (publisherStyle) 0f else value.coerceIn(0, 10) / 100f
    }
}
