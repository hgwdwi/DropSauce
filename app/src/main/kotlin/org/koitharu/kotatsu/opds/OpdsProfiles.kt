package org.koitharu.kotatsu.opds

import android.content.SharedPreferences

internal object OpdsProfiles {
    const val MAX_PROFILES = 20

    fun canonical(raw: String): String {
        val url = OpdsCatalog.secureUrl(raw)
        require(url.query == null && url.fragment == null) { "Saved endpoints must not contain query parameters or fragments" }
        return url.toString()
    }

    fun list(preferences: SharedPreferences): List<String> =
        preferences.getStringSet("endpoints", emptySet()).orEmpty()
            .mapNotNull { runCatching { canonical(it) }.getOrNull() }
            .distinct().sorted().take(MAX_PROFILES)

    fun save(preferences: SharedPreferences, raw: String) {
        val endpoint = canonical(raw)
        val updated = (list(preferences) + endpoint).distinct()
        require(updated.size <= MAX_PROFILES) { "Too many saved OPDS servers" }
        preferences.edit().putStringSet("endpoints", updated.toSet()).apply()
    }

    fun remove(preferences: SharedPreferences, endpoint: String) {
        preferences.edit().putStringSet("endpoints", (list(preferences) - endpoint).toSet()).apply()
    }
}
