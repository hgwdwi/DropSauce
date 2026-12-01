package org.koitharu.kotatsu.legado

/** Conservative static volume marker. No variables, dynamic evaluation, regex replacement or AJAX. */
internal class LegadoVolumeRule private constructor(private val rule: LegadoStaticRule) {
    fun matches(row: Any): Boolean = rule.values(row).any { value ->
        val marker = value.trim()
        marker.isNotEmpty() && !marker.equals("false", ignoreCase = true) && marker != "0" &&
            !marker.equals("null", ignoreCase = true)
    }

    companion object {
        fun parse(raw: String): LegadoVolumeRule {
            require(raw.length in 1..512)
            require(listOf("@js", "<js", "{{", "@put", "@get", "##", "@regex").none {
                raw.contains(it, ignoreCase = true)
            }) { "Volume marker must be static" }
            // Restrict to a single selector: ambiguous branch expressions are not predicates.
            require(listOf("&&", "||", "%%").none { raw.contains(it) })
            val rule = LegadoStaticRule.parse(raw, false)
            require(rule.extractions.all { it in setOf("text", "ownText", "textNodes", "content", "title") })
            return LegadoVolumeRule(rule)
        }
    }
}
