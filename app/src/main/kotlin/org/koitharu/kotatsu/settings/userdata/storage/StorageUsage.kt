package org.koitharu.kotatsu.settings.userdata.storage

data class StorageUsage(
	val savedManga: Item,
	val pagesCache: Item,
	val otherCache: Item,
	val available: Item,
	val onlineNovelCache: Item = Item(0L, 0f),
) {
	data class Item(
		val bytes: Long,
		val percent: Float,
	)
}
