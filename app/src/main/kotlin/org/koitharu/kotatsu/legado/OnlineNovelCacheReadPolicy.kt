package org.koitharu.kotatsu.legado

/** Rich cache is checked first by the caller; this policy governs plain-text fallback only. */
internal object OnlineNovelCacheReadPolicy {
    fun preferredPlain(text: String?, offline: Boolean, preferCachedText: Boolean): String? =
        text?.takeIf { (offline || preferCachedText) && it.isNotBlank() && it.length <= 2_000_000 }

    fun allowPrefetch(enabled: Boolean, offline: Boolean, weakNetwork: Boolean): Boolean =
        enabled && !offline && !weakNetwork
}
