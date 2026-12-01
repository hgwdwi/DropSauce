package org.koitharu.kotatsu.lnreader

/** Stable, single-path-segment identifiers for the LNReader plugin registry. */
internal object LnPluginIdentity {
    private val pattern = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")
    fun valid(id: String): Boolean = pattern.matches(id) &&
        !id.equals("constructor", ignoreCase = true) &&
        !id.equals("prototype", ignoreCase = true)
}
