package org.koitharu.kotatsu.legado

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.safety.Safelist

/**
 * Opt-in illustration-aware chapter extraction. This is a pure transform:
 * it never performs network requests or executes source scripts.
 *
 * RC4-A deliberately admits only same-origin HTTP(S) raster candidates.
 * Actual MIME, byte size and decoded image dimensions must be checked by
 * the later download stage before an image is written into an EPUB.
 */
internal object LegadoIllustrationHtml {
    private const val MAX_IMAGES = 40
    private const val MAX_URL_LENGTH = 4096

    fun sanitize(fragment: String, pageUrl: String, sourceUrl: String): String {
        val origin = LegadoUrl.parse(sourceUrl)
        val page = LegadoUrl.parse(pageUrl)
        require(LegadoRedirectPolicy.isSameOrigin(origin, page))
        val body = Jsoup.parseBodyFragment(fragment, pageUrl).body()
        body.select("script,style,noscript,iframe,object,embed,form,svg,video,audio").remove()
        var accepted = 0
        for (image in body.select("img")) {
            val url = sequenceOf("data-src", "data-original", "src")
                .map { image.attr(it).trim() }
                .mapNotNull { value ->
                    if (value.isEmpty() || value.length > MAX_URL_LENGTH ||
                        value.any { it.code < 32 || it.code == 127 }) null
                    else runCatching {
                        val target = LegadoUrl.resolve(page, value) ?: error("Invalid image URL")
                        require(target.scheme in setOf("http", "https"))
                        require(target.username.isEmpty() && target.password.isEmpty())
                        require(LegadoRedirectPolicy.isSameOrigin(origin, target))
                        target.newBuilder().fragment(null).build().toString()
                    }.getOrNull()
                }.firstOrNull()
            if (url == null || accepted >= MAX_IMAGES) {
                image.remove()
                continue
            }
            accepted++
            image.clearAttributes()
                .attr("src", url)
                .attr("alt", "Illustration")
        }
        val allow = Safelist.none().addTags(
            "p", "br", "div", "span", "h1", "h2", "h3", "h4", "strong", "b",
            "em", "i", "u", "blockquote", "hr", "ul", "ol", "li", "ruby", "rt", "rp", "img",
        ).addAttributes("img", "src", "alt")
            .addProtocols("img", "src", "http", "https")
        return Jsoup.clean(body.html(), pageUrl, allow, Document.OutputSettings().prettyPrint(false))
    }
}
