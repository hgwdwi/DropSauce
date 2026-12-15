package io.github.hgwdwi.tsubakireader.next.reader

import android.content.Context
import java.security.MessageDigest

internal enum class NovelReaderTheme(val label: String) {
    SYSTEM("跟随系统"), LIGHT("白天"), SEPIA("护眼"), DARK("夜间")
}

internal enum class NovelReaderFont(val label: String) {
    SYSTEM("默认"), SERIF("衬线"), SANS_SERIF("无衬线")
}

internal data class NovelReaderPreferences(
    val fontSize: Int = 18,
    val lineSpacing: Int = 16,
    val theme: NovelReaderTheme = NovelReaderTheme.SYSTEM,
    val font: NovelReaderFont = NovelReaderFont.SYSTEM,
) {
    fun normalized() = copy(fontSize = fontSize.coerceIn(14, 32), lineSpacing = lineSpacing.coerceIn(12, 22))
    fun layoutKey(widthDp: Int, density: Float, fontScale: Float): String =
        "$fontSize:$lineSpacing:${font.name}:$widthDp:$density:$fontScale"
}

internal class NovelReaderStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("novel-reader-v1", Context.MODE_PRIVATE)

    fun preferences(): NovelReaderPreferences = NovelReaderPreferences(
        fontSize = prefs.getInt("font-size", 18),
        lineSpacing = prefs.getInt("line-spacing", 16),
        theme = runCatching { NovelReaderTheme.valueOf(prefs.getString("theme", "SYSTEM").orEmpty()) }
            .getOrDefault(NovelReaderTheme.SYSTEM),
        font = runCatching { NovelReaderFont.valueOf(prefs.getString("font", "SYSTEM").orEmpty()) }
            .getOrDefault(NovelReaderFont.SYSTEM),
    ).normalized()

    fun savePreferences(value: NovelReaderPreferences) {
        val safe = value.normalized()
        prefs.edit().putInt("font-size", safe.fontSize).putInt("line-spacing", safe.lineSpacing)
            .putString("theme", safe.theme.name).putString("font", safe.font.name).apply()
    }

    /**
     * Chapter identity includes the work/source, not only a possibly shared URL.
     * Changed text invalidates saved positions; changed layout keeps the paragraph but resets its pixel offset.
     */
    fun restore(chapterKey: String, contentKey: String, layoutKey: String, itemCount: Int): Pair<Int, Int> {
        if (itemCount <= 0) return 0 to 0
        val key = "progress:" + novelReaderDigest(chapterKey)
        if (prefs.getString("$key:content", null) != contentKey) return 0 to 0
        val index = prefs.getInt("$key:index", 0).coerceIn(0, itemCount - 1)
        val offset = if (prefs.getString("$key:layout", null) == layoutKey)
            prefs.getInt("$key:offset", 0).coerceIn(0, MAX_OFFSET) else 0
        return index to offset
    }

    fun save(chapterKey: String, contentKey: String, layoutKey: String, index: Int, offset: Int, itemCount: Int) {
        if (itemCount <= 0) return
        val key = "progress:" + novelReaderDigest(chapterKey)
        prefs.edit().putString("$key:content", contentKey).putString("$key:layout", layoutKey)
            .putInt("$key:index", index.coerceIn(0, itemCount - 1))
            .putInt("$key:offset", offset.coerceIn(0, MAX_OFFSET)).apply()
    }

    private companion object { const val MAX_OFFSET = 1_000_000 }
}

internal fun novelReaderDigest(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
