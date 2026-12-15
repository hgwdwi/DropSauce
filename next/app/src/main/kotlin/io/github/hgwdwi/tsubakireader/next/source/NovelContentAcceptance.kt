package io.github.hgwdwi.tsubakireader.next.source

/** Conservative source-verification heuristic, not a restriction on reading short chapters. */
internal object NovelContentAcceptance {
    const val MIN_TEXT_CHARACTERS = 120
    private const val MAX_NOTICE_CHARACTERS = 500
    private val accessNotice = Regex(
        "^(?:提示[：:]?\\s*)?(?:请先登录|請先登入|請先登錄|请登录后|請登入後|登入後才能|登录后才能|本章需付费|本章需付費|此章節僅限|此章节仅限|您沒有權限|您没有权限|訪問受限|访问受限|access denied|please log in|please sign in|sign in to read|ログインしてください|ログインが必要)",
        RegexOption.IGNORE_CASE
    )

    // A long chapter may still contain a site's explicit partial-load notice.
    // Match a standalone notice or a bracketed site notice, not an ordinary
    // sentence in the middle of the novel.
    private val incompleteNotice = Regex(
        """(?:[（(【]\s*(?:正文|[内內]容)(?:加[载載]|載入|载入)[失][败敗][^）)】\r\n]{0,160}[）)】])|(?:^\s*(?:[…….\s]+)?(?:正文|[内內]容)(?:加[载載]|載入|载入)失[败敗](?:[，,。！!：:]\s*[^\r\n]{0,120})?\s*$)""",
        RegexOption.MULTILINE
    )

    fun hasIncompleteNotice(text: String): Boolean =
        incompleteNotice.containsMatchIn(text)

    fun meaningfulCharacters(text: String): Int = text.count { it.isLetterOrDigit() }

    fun isAccessNotice(text: String): Boolean =
        meaningfulCharacters(text) <= MAX_NOTICE_CHARACTERS && accessNotice.containsMatchIn(text.trim())

    /** Ignore whitespace differences but keep punctuation and case. */
    fun fingerprint(text: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        val normalized = text.filterNot(Char::isWhitespace)
        return digest.digest(normalized.encodeToByteArray()).joinToString("") {
            (it.toInt() and 0xff).toString(16).padStart(2, '0')
        }
    }

    /** Returns a safe reason rather than logging source text. */
    fun rejectionReason(text: String): String? {
        val count = meaningfulCharacters(text)
        if (hasIncompleteNotice(text)) return "正文包含内容加载失败提示"
        if (isAccessNotice(text))
            return "正文疑似登录、付费或访问限制提示"
        if (count < MIN_TEXT_CHARACTERS)
            return "有效正文仅 ${count} 字符，至少需要 ${MIN_TEXT_CHARACTERS} 字符"
        return null
    }
}
