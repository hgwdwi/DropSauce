package org.koitharu.kotatsu.reader.domain

/**
 * Splits an ordered page sequence into progressively larger batches.
 * The first batch uses [startSize], then each batch grows by one until [maxChunkSize].
 */
internal object ReaderPreloadChunker {

	fun <T> rollingChunked(
		items: List<T>,
		startSize: Int,
		maxChunkSize: Int,
	): List<List<T>> {
		if (items.isEmpty()) return emptyList()
		require(startSize > 0) { "startSize must be positive" }
		require(maxChunkSize >= startSize) { "maxChunkSize must be >= startSize" }

		val result = ArrayList<List<T>>()
		var chunkSize = startSize
		var index = 0
		while (index < items.size) {
			result.add(items.subList(index, minOf(index + chunkSize, items.size)))
			index += chunkSize
			if (chunkSize < maxChunkSize) chunkSize++
		}
		return result
	}
}
