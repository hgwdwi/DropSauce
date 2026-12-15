package io.github.hgwdwi.tsubakireader.next.source

/** Conservative source-verification heuristic, not a restriction on reading short chapters. */
internal object NovelContentAcceptance {
    const val MIN_TEXT_CHARACTERS = 120
    private const val MAX_NOTICE_CHARACTERS = 500
    private val accessNotice = Regex(
        "^(?:提示[：:]?\\s*)?(?:请先登录|請先登入|請先登錄|请登录后|請登入後|登入後才能|登录后才能|本章需付费|本章需付費|此章節僅限|此章节仅限|您沒有權限|您没有权限|訪問受限|访问受限|access denied|please log in|please sign in|sign in to read|ログインしてください|ログインが必要)",
        RegexOption.IGNORE_CASE
    )

    fun meaningfulCharacters(text: String): Int = text.count { it.isLetterOrDigit() }

    /** Returns a safe reason rather than logging source text. */
    fun rejectionReason(text: String): String? {
        val trimmed = text.trim()
        val count = meaningfulCharacters(trimmed)
        if (count <= MAX_NOTICE_CHARACTERS && accessNotice.containsMatchIn(trimmed))
            return "正文疑似登录、付费或访问限制提示"
        if (count < MIN_TEXT_CHARACTERS)
            return "有效正文仅 ${count} 字符，至少需要 ${MIN_TEXT_CHARACTERS} 字符"
        return null
    }
}
