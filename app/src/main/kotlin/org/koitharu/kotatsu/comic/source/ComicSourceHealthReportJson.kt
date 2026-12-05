package org.koitharu.kotatsu.comic.source

/**
 * Exports only source display names and bounded stage outcomes for acceptance tooling.
 * Deliberately excludes source identifiers, URLs, search terms, diagnostics and credentials.
 */
internal fun buildComicSourceHealthReportJson(reports: List<ComicSourceHealthReport>): String {
    require(reports.size in 1..5) { "Export between one and five source reports" }
    val sources = reports.joinToString(",") { report ->
        val safeName = report.sourceName
            .replace(Regex("""(?i)\bhttps?://[^\s"'<>]+"""), "[URL redacted]")
            .take(128)
            .ifBlank { "Unnamed source" }
        val stages = report.stages.joinToString(",") { stage ->
            """{"name":${stage.name.toJsonStringValue()},"status":${stage.status.name.toJsonStringValue()},"itemCount":${stage.itemCount}}"""
        }
        """{"sourceName":${safeName.toJsonStringValue()},"overall":${report.overall.name.toJsonStringValue()},"stages":[$stages]}"""
    }
    return """{"schemaVersion":1,"sourceCount":${reports.size},"sources":[$sources]}"""
}

private fun String.toJsonStringValue(): String = buildString {
    append('"')
    for (character in this@toJsonStringValue) {
        when (character) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> {
                if (character.code < 0x20) {
                    append("\\u")
                    append(character.code.toString(16).padStart(4, '0'))
                } else {
                    append(character)
                }
            }
        }
    }
    append('"')
}
