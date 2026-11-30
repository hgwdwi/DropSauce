package org.koitharu.kotatsu.legado

/** Immutable, dialog-local search snapshot. Failed requests never advance it. */
internal data class LegadoSearchPages(
    val query: String,
    val page: Int,
    val books: List<LegadoCssReader.Book>,
    val stop: Stop?,
) {
    enum class Stop { EMPTY, REPEATED, LIMIT, SAME_REQUEST }

    val canLoadMore: Boolean get() = stop == null

    fun append(incoming: List<LegadoCssReader.Book>, distinctNextRequest: Boolean): LegadoSearchPages {
        check(canLoadMore)
        return merge(query, page + 1, books, incoming, distinctNextRequest)
    }

    companion object {
        const val MAX_PAGES = 20
        const val MAX_BOOKS = 200

        fun first(query: String, incoming: List<LegadoCssReader.Book>, distinctNextRequest: Boolean): LegadoSearchPages =
            merge(query, 1, emptyList(), incoming, distinctNextRequest)

        private fun merge(
            query: String,
            page: Int,
            previous: List<LegadoCssReader.Book>,
            incoming: List<LegadoCssReader.Book>,
            distinctNextRequest: Boolean,
        ): LegadoSearchPages {
            require(query.isNotBlank() && page in 1..MAX_PAGES)
            val merged = (previous.asSequence() + incoming.asSequence()).distinctBy { it.url }
                .take(MAX_BOOKS).toList()
            val stop = when {
                incoming.isEmpty() -> Stop.EMPTY
                merged.size == previous.size -> Stop.REPEATED
                page >= MAX_PAGES || merged.size >= MAX_BOOKS -> Stop.LIMIT
                !distinctNextRequest -> Stop.SAME_REQUEST
                else -> null
            }
            return LegadoSearchPages(query, page, merged, stop)
        }
    }
}
