package org.koitharu.kotatsu.download.ui.worker

import androidx.work.Data
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koitharu.kotatsu.core.prefs.DownloadFormat
import java.io.File

class DownloadTaskTest {

	@Test
	fun `download task survives work data serialization without losing options`() {
		val task = DownloadTask(
			mangaId = 9_100_001L,
			isPaused = true,
			isSilent = true,
			chaptersIds = longArrayOf(11L, 13L, 17L, 19L),
			destination = File("/tmp/dropsauce-download-fixture"),
			format = DownloadFormat.MULTIPLE_CBZ,
			allowMeteredNetwork = false,
		)

		val restored = DownloadTask(task.toData())

		assertEquals(task, restored)
		assertEquals(task.hashCode(), restored.hashCode())
		assertTrue(restored.isPaused)
		assertTrue(restored.isSilent)
		assertEquals(listOf(11L, 13L, 17L, 19L), restored.chaptersIds?.toList())
		assertEquals(DownloadFormat.MULTIPLE_CBZ, restored.format)
		assertTrue(!restored.allowMeteredNetwork)
	}

	@Test
	fun `empty chapter selection is normalized to all chapters after restoration`() {
		val task = DownloadTask(
			mangaId = 9_100_002L,
			isPaused = false,
			isSilent = false,
			chaptersIds = longArrayOf(),
			destination = null,
			format = null,
			allowMeteredNetwork = true,
		)

		val restored = DownloadTask(task.toData())

		assertNull(restored.chaptersIds)
		assertNull(restored.destination)
		assertNull(restored.format)
		assertTrue(restored.allowMeteredNetwork)
	}

	@Test
	fun `unknown serialized download format safely falls back to automatic format`() {
		val data = Data.Builder()
			.putLong("manga_id", 9_100_003L)
			.putString("format", "FUTURE_FORMAT")
			.putLongArray("chapters", longArrayOf())
			.build()

		val restored = DownloadTask(data)

		assertEquals(9_100_003L, restored.mangaId)
		assertNull(restored.format)
		assertNull(restored.chaptersIds)
		assertTrue(restored.allowMeteredNetwork)
	}
}
