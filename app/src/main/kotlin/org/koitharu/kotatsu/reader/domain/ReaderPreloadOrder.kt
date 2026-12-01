package org.koitharu.kotatsu.reader.domain

/** Orders pages so background work follows the direction in which a Webtoon is moving. */
internal object ReaderPreloadOrder {

    fun indices(
        size: Int,
        currentIndex: Int,
        direction: ReaderScrollDirection,
    ): List<Int> {
        if (size <= 0 || currentIndex !in 0 until size) return emptyList()
        return buildList(size) {
            add(currentIndex)
            when (direction) {
                ReaderScrollDirection.FORWARD -> {
                    addAll(currentIndex + 1 until size)
                    addAll(currentIndex - 1 downTo 0)
                }
                ReaderScrollDirection.BACKWARD -> {
                    addAll(currentIndex - 1 downTo 0)
                    addAll(currentIndex + 1 until size)
                }
                ReaderScrollDirection.IDLE -> {
                    if (currentIndex > 0) add(currentIndex - 1)
                    if (currentIndex + 1 < size) add(currentIndex + 1)
                    addAll(currentIndex + 2 until size)
                }
            }
        }
    }
}
