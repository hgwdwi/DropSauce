package org.koitharu.kotatsu.details.ui.pager.pages

import coil3.key.Keyer
import coil3.request.Options
import org.koitharu.kotatsu.parsers.model.MangaPage
import org.koitharu.kotatsu.local.data.NativePageCacheKey

class MangaPageKeyer : Keyer<MangaPage> {

	override fun key(data: MangaPage, options: Options) = NativePageCacheKey.create(data)
}
