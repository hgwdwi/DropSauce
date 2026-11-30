package org.koitharu.kotatsu.core.prefs

/** Null means no prior app preference; empty is an intentional follow-system selection. */
internal fun initialAppLocaleTag(storedTag: String?, platformTags: String?): String? =
    if (storedTag != null) null else platformTags?.takeIf { it.isNotEmpty() } ?: "zh-CN"
