package org.koitharu.kotatsu.legado

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.net.IDN
import java.util.Locale

/**
 * Canonical HTTP(S) URL parsing for Legado sources.
 *
 * OkHttp expects an ASCII host at its URL boundary. Convert only the authority's
 * hostname with IDN.toASCII before parsing, preserving path, query, fragment,
 * and explicit port for OkHttp to validate.
 */
internal object LegadoUrl {

    private val absoluteScheme = Regex("""^[A-Za-z][A-Za-z0-9+.-]*://""")

    fun parse(value: String): HttpUrl {
        require(value.length in 1..8192) { "Invalid URL length" }
        require(value.none { it.isISOControl() || it == '\\' }) { "Ambiguous URL characters" }
        val input = value.trim()
        val schemeEnd = input.indexOf("://")
        require(schemeEnd > 0) { "Absolute HTTP(S) URL required" }
        val scheme = input.substring(0, schemeEnd).lowercase(Locale.ROOT)
        require(scheme == "http" || scheme == "https") { "Unsupported URL scheme" }

        val authorityStart = schemeEnd + 3
        val authorityEnd = input.indexOfAny(charArrayOf('/', '?', '#'), authorityStart)
            .let { if (it < 0) input.length else it }
        val authority = input.substring(authorityStart, authorityEnd)
        require(authority.isNotBlank() && '@' !in authority) { "Invalid URL authority" }

        val normalizedAuthority = if (authority.startsWith("[")) {
            val closing = authority.indexOf(']')
            require(closing > 1) { "Invalid IPv6 authority" }
            val suffix = authority.substring(closing + 1)
            require(
                suffix.isEmpty() ||
                    (suffix.startsWith(":") && suffix.length > 1 && suffix.drop(1).all { it in '0'..'9' })
            ) { "Invalid URL port" }
            authority
        } else {
            val colonCount = authority.count { it == ':' }
            require(colonCount <= 1) { "IPv6 addresses must use brackets" }
            val host = if (colonCount == 1) authority.substringBeforeLast(':') else authority
            val port = if (colonCount == 1) authority.substring(host.length) else ""
            require(host.isNotBlank()) { "Missing URL host" }
            require(
                port.isEmpty() ||
                    (port.startsWith(":") && port.length > 1 && port.drop(1).all { it in '0'..'9' })
            ) { "Invalid URL port" }
            val asciiHost = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES).lowercase(Locale.ROOT)
            require(asciiHost.isNotBlank() && asciiHost.length <= 253) { "Invalid URL host" }
            asciiHost + port
        }

        val normalized = input.substring(0, authorityStart) +
            normalizedAuthority + input.substring(authorityEnd)
        val url = normalized.toHttpUrl()
        require(url.username.isEmpty() && url.password.isEmpty()) { "URL credentials are not supported" }
        return url
    }

    /** Resolve relative links normally and parse absolute/authority URLs through IDN normalization. */
    fun resolve(base: HttpUrl, link: String): HttpUrl? {
        if (link.length !in 1..8192 || link.any { it.isISOControl() || it == '\\' }) return null
        val value = link.trim()
        if (value.isEmpty()) return null
        return when {
            value.startsWith("//") -> runCatching { parse("${base.scheme}:$value") }.getOrNull()
            absoluteScheme.containsMatchIn(value) -> runCatching { parse(value) }.getOrNull()
            else -> base.resolve(value)
        }
    }
}
