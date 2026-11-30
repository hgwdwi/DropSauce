package org.koitharu.kotatsu.local.data.input

import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Entities
import org.jsoup.safety.Safelist
import java.io.OutputStream
import java.security.MessageDigest
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Separate EPUB 3 writer for bounded, user-requested illustrated snapshots. */
internal object IllustratedNovelEpubWriter {
    data class Chapter(val title: String, val html: String)
    const val MAX_TOTAL_IMAGE_BYTES = 32 * 1024 * 1024
    private const val MAX_IMAGES = 80
    private const val MAX_HTML_CHARS = 2_000_000
    private const val MAX_CHAPTERS = 10

    private fun validateChapters(chapters: List<Chapter>) {
        require(chapters.size in 1..MAX_CHAPTERS)
        require(chapters.sumOf { it.html.length.toLong() } <= MAX_HTML_CHARS)
    }

    fun imageUrls(chapters: List<Chapter>): Set<String> {
        validateChapters(chapters)
        val urls = LinkedHashSet<String>()
        var count = 0
        for (chapter in chapters) {
            val body = Jsoup.parseBodyFragment(chapter.html).body()
            for (img in body.select("img[src]")) {
                val url = img.attr("src")
                require(url.startsWith("https://", true) || url.startsWith("http://", true))
                require(url.length <= 4096 && ++count <= MAX_IMAGES) { "Too many illustrations" }
                urls.add(url)
            }
        }
        return urls
    }

    fun write(
        title: String,
        chapters: List<Chapter>,
        assets: Map<String, NovelIllustration>,
        output: OutputStream,
    ) {
        val urls = imageUrls(chapters)
        require(urls == assets.keys) { "Missing or unexpected illustration assets" }
        require(assets.values.sumOf { it.bytes.size.toLong() } <= MAX_TOTAL_IMAGE_BYTES)
        val images = LinkedHashMap<String, NovelIllustration>()
        val paths = urls.associateWith { url ->
            val asset = assets.getValue(url)
            val hash = MessageDigest.getInstance("SHA-256").digest(asset.bytes)
                .joinToString("") { "%02x".format(it.toInt() and 255) }
            val path = "images/$hash.${asset.extension}"
            images.putIfAbsent(path, asset)
            path
        }
        val allow = Safelist.none().addTags(
            "p", "br", "div", "span", "h1", "h2", "h3", "h4", "strong", "b",
            "em", "i", "u", "blockquote", "hr", "ul", "ol", "li", "ruby", "rt", "rp", "img",
        ).addAttributes("img", "src", "alt")
        val settings = Document.OutputSettings().syntax(Document.OutputSettings.Syntax.xml)
            .escapeMode(Entities.EscapeMode.xhtml).prettyPrint(false)
        val bodies = chapters.map { chapter ->
            val body = Jsoup.parseBodyFragment(chapter.html).body()
            body.select("script,style,noscript,iframe,object,embed,form,svg,video,audio").remove()
            for (img in body.select("img")) {
                val path = paths[img.attr("src")]
                if (path == null) img.remove() else img.clearAttributes().attr("src", path)
            }
            val cleaned = Jsoup.clean(body.html(), "", allow, settings)
            val check = Jsoup.parseBodyFragment(cleaned)
            require(check.text().isNotBlank() || check.select("img[src]").isNotEmpty()) { "Empty illustrated chapter" }
            cleaned
        }
        val language = if (chapters.any { c ->
            (c.title + Jsoup.parseBodyFragment(c.html).text()).any { it in '\u3040'..'\u30ff' }
        }) "ja" else "zh"
        val manifest = StringBuilder()
        val spine = StringBuilder()
        val nav = StringBuilder()
        ZipOutputStream(output).use { zip ->
            val mime = "application/epub+zip".toByteArray(Charsets.UTF_8)
            zip.putNextEntry(ZipEntry("mimetype").apply {
                method = ZipEntry.STORED
                size = mime.size.toLong()
                compressedSize = size
                crc = CRC32().apply { update(mime) }.value
            })
            zip.write(mime)
            zip.closeEntry()
            zip.text("META-INF/container.xml", """<?xml version="1.0" encoding="UTF-8"?><container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="EPUB/book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            images.entries.forEachIndexed { i, (path, asset) ->
                zip.putNextEntry(ZipEntry("EPUB/$path"))
                zip.write(asset.bytes)
                zip.closeEntry()
                manifest.append("""<item id="img$i" href="$path" media-type="${asset.mime}"/>""")
            }
            chapters.forEachIndexed { i, chapter ->
                val id = "ch${i + 1}"
                val label = xml(chapter.title)
                manifest.append("""<item id="$id" href="$id.xhtml" media-type="application/xhtml+xml"/>""")
                spine.append("""<itemref idref="$id"/>""")
                nav.append("""<li><a href="$id.xhtml">$label</a></li>""")
                zip.text("EPUB/$id.xhtml", """<?xml version="1.0" encoding="UTF-8"?><html xmlns="http://www.w3.org/1999/xhtml" xml:lang="$language"><head><title>$label</title><style>img { max-width: 100%; height: auto; }</style></head><body><h1>$label</h1>${bodies[i]}</body></html>""")
            }
            zip.text("EPUB/nav.xhtml", """<?xml version="1.0" encoding="UTF-8"?><html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops" xml:lang="$language"><head><title>目录</title></head><body><nav epub:type="toc"><h1>目录</h1><ol>$nav</ol></nav></body></html>""")
            val id = "urn:uuid:" + UUID.randomUUID()
            val modified = Instant.now().truncatedTo(ChronoUnit.SECONDS)
            zip.text("EPUB/book.opf", """<?xml version="1.0" encoding="UTF-8"?><package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="book-id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="book-id">$id</dc:identifier><dc:title>${xml(title.ifBlank { "未命名小说" })}</dc:title><dc:language>$language</dc:language><meta property="dcterms:modified">$modified</meta></metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>$manifest</manifest><spine>$spine</spine></package>""")
        }
    }

    private fun ZipOutputStream.text(path: String, content: String) {
        putNextEntry(ZipEntry(path))
        write(content.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun xml(value: String) = buildString {
        for (ch in value) when (ch) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            else -> if (ch == '\n' || ch == '\r' || ch == '\t' || ch >= ' ') append(ch)
        }
    }
}
