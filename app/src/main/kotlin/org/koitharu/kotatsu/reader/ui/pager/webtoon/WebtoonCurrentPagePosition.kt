package org.koitharu.kotatsu.reader.ui.pager.webtoon

/** Resolves the page to persist when the preferred bottom reading line falls in empty space. */
internal object WebtoonCurrentPagePosition {

	private const val NO_POSITION = -1

	fun resolve(
		hitPosition: Int,
		firstVisiblePosition: Int,
		lastVisiblePosition: Int,
	): Int = when {
		hitPosition != NO_POSITION -> hitPosition
		lastVisiblePosition != NO_POSITION -> lastVisiblePosition
		else -> firstVisiblePosition
	}
}
