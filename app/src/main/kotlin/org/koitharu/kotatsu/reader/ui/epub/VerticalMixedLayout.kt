package org.koitharu.kotatsu.reader.ui.epub

/**
 * Compose text pages and dedicated illustration pages without changing
 * the source UTF-16 offset space. Ruby readings are visually distributed
 * across their base cells, not claimed to be per-kanji pronunciations.
 */
internal object VerticalMixedLayout {
    data class Ruby(val start: Int, val end: Int, val base: String, val reading: String)
    data class Image(val start: Int, val end: Int, val key: Int)
    private data class Event(val start: Int, val end: Int, val ruby: Ruby? = null, val image: Image? = null)

    fun paginate(
        text: String,
        ruby: List<Ruby>,
        images: List<Image>,
        rows: Int,
        columns: Int,
    ): List<VerticalNovelLayout.Page> {
        require(text.length <= 200_000 && rows in 2..256 && columns in 1..128)
        require(ruby.size + images.size <= 20_000)
        val events = (ruby.map { Event(it.start, it.end, ruby = it) } +
            images.map { Event(it.start, it.end, image = it) }).sortedBy { it.start }
        var previous = 0
        for (event in events) {
            require(event.start >= previous && event.end > event.start && event.end <= text.length) {
                "Overlapping or invalid rich-text spans"
            }
            previous = event.end
        }
        val result = ArrayList<VerticalNovelLayout.Page>()
        val pending = ArrayList<VerticalNovelLayout.Token>()
        fun addPlain(start: Int, end: Int) {
            if (start == end) return
            pending.addAll(VerticalNovelLayout.tokenize(text.substring(start, end)).map {
                it.copy(start = it.start + start, end = it.end + start)
            })
        }
        fun flush() {
            result.addAll(VerticalNovelLayout.paginateTokens(pending, rows, columns))
            pending.clear()
        }
        var cursor = 0
        for (event in events) {
            addPlain(cursor, event.start)
            val image = event.image
            val annotation = event.ruby
            if (image != null) {
                flush()
                result.add(VerticalNovelLayout.Page(emptyList(), image.start, image.end, image.key))
            } else if (annotation != null) {
                val base = VerticalNovelLayout.tokenize(annotation.base)
                val reading = VerticalNovelLayout.tokenize(annotation.reading)
                // Only represent a simple contiguous base prefix. Otherwise retain literal source.
                if (base.isEmpty() || reading.isEmpty() || annotation.base.length > event.end - event.start ||
                    !text.regionMatches(event.start, annotation.base, 0, annotation.base.length) ||
                    base.any { it.orientation == VerticalNovelLayout.Orientation.BREAK } ||
                    reading.any { it.orientation == VerticalNovelLayout.Orientation.BREAK }) {
                    addPlain(event.start, event.end)
                } else {
                    for ((index, token) in base.withIndex()) {
                        val from = index * reading.size / base.size
                        val until = (index + 1) * reading.size / base.size
                        val start = event.start + token.start
                        val end = if (index == base.lastIndex) event.end else event.start + token.end
                        pending.add(token.copy(start = start, end = end,
                            source = text.substring(start, end),
                            reading = reading.subList(from, until).joinToString("") { it.source }))
                    }
                }
            }
            cursor = event.end
        }
        addPlain(cursor, text.length)
        flush()
        return result
    }
}
