package org.koitharu.kotatsu.local.data.importer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SingleMangaImporterRegressionTest {

	@Test
	fun `ordinary document uri is not assumed to be a directory`() {
		val source = source()
		val isDirectory = source
			.substringAfter("private fun isDirectory(uri: Uri): Boolean")
			.substringBefore("\n\t}")
			.replace(Regex("\\s+"), "")

		assertTrue(isDirectory.contains("?.isDirectory==true"))
		assertFalse(isDirectory.contains("}.isSuccess"))
	}

	@Test
	fun `archive import uses staging before publishing`() {
		val source = source().substringAfter("private suspend fun importFile(")
			.substringBefore("internal suspend fun importGeneratedNovel(")
		assertTrue(source.contains("StagedArchiveImport.run("))
		assertTrue(source.contains("validate ="))
		assertTrue(source.contains("readPublished ="))
		assertFalse(source.contains("File(getOutputDir(), name)"))
	}

	private fun source(): String {
		val relativePath =
			"org/koitharu/kotatsu/local/data/importer/SingleMangaImporter.kt"
		return sequenceOf(
			File("src/main/kotlin", relativePath),
			File("app/src/main/kotlin", relativePath),
		)
			.firstOrNull(File::isFile)
			?.readText()
			?: error("Cannot find production source: $relativePath")
	}
}
