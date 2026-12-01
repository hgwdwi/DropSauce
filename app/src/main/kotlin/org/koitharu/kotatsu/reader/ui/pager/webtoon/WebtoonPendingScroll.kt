package org.koitharu.kotatsu.reader.ui.pager.webtoon

/** Pending pixel offset belongs to a particular bound page, including a valid zero offset. */
internal class WebtoonPendingScroll {
	private var key: Pair<Long, Long>? = null
	private var offset: Int? = null

	fun bind(chapterId: Long, pageId: Long) {
		val next = chapterId to pageId
		if (key != next) {
			offset = null
			key = next
		}
	}

	fun set(scroll: Int) {
		if (key != null) offset = scroll.coerceAtLeast(0)
	}

	fun peek(): Int? = offset

	fun take(): Int? = offset.also { offset = null }

	fun clear() {
		key = null
		offset = null
	}
}
