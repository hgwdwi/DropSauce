package org.koitharu.kotatsu.legado

/** Explicit opaque sRGB roles. Keep established page background/foreground unchanged. */
internal data class OnlineReaderColors(
    val dark: Boolean,
    val background: Long,
    val foreground: Long,
    val muted: Long,
    val accent: Long,
    val onAccent: Long,
    val container: Long,
    val outline: Long,
    val error: Long,
    val onError: Long,
    val errorContainer: Long,
)

internal object OnlineReaderColorRoles {
    val paper = OnlineReaderColors(false, 0xFFF5EEDD, 0xFF302B23, 0xFF655A49,
        0xFF65502F, 0xFFFFFFFF, 0xFFE6DAC0, 0xFF82745E,
        0xFF9A2929, 0xFFFFFFFF, 0xFFF6D9D2)
    val dark = OnlineReaderColors(true, 0xFF22252A, 0xFFE5E7EB, 0xFFB9BEC7,
        0xFFB8C8DF, 0xFF202C3D, 0xFF353D4B, 0xFF969DA9,
        0xFFFFB4AB, 0xFF601410, 0xFF52302D)
    val oled = OnlineReaderColors(true, 0xFF000000, 0xFFD8D8D8, 0xFFAAAAAA,
        0xFFBFCBDD, 0xFF202B39, 0xFF202327, 0xFF8B929C,
        0xFFFFB4AB, 0xFF601410, 0xFF492523)
    val green = OnlineReaderColors(false, 0xFFE5EFDC, 0xFF26362B, 0xFF50624C,
        0xFF3F5D43, 0xFFFFFFFF, 0xFFD0E1C8, 0xFF6F8269,
        0xFF972A2A, 0xFFFFFFFF, 0xFFF5DAD2)

    val fixed = listOf(paper, dark, oled, green)
}
