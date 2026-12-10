package org.koitharu.kotatsu.extensions.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koitharu.kotatsu.core.model.ContentWarning

class ExternalExtensionRuntimeTest {

	@Test
	fun `sources from multiple extension packages are merged without dropping non-catalogue sources`() {
		val firstManga = Source(id = 101L, name = "Manga A")
		val nonCatalogue = Source(id = 102L, name = "Login helper", isCatalogue = false)
		val secondManga = Source(id = 201L, name = "Manga B")

		val processed = processExternalExtensionResults(
			results = listOf(
				LoadResult.Success(Extension("extension.one", ContentWarning.SAFE, listOf(firstManga, nonCatalogue))),
				LoadResult.Success(Extension("extension.two", ContentWarning.MIXED, listOf(secondManga))),
			),
			successOf = { (it as? LoadResult.Success)?.extension },
			errorOf = { it as? LoadResult.Failure },
			untrustedPackageNameOf = { (it as? LoadResult.Untrusted)?.packageName },
			successSources = { it.sources },
			successPackageName = { it.packageName },
			successContentWarning = { it.contentWarning },
			sourceId = { it.id },
			asCatalogueSource = { source -> source.takeIf { it.isCatalogue } },
			catalogueSourceName = { it.name },
			buildWrappedSource = { source, packageName, warning, hasDuplicateName ->
				WrappedSource(source.id, packageName, warning, hasDuplicateName)
			},
		)

		assertEquals(2, processed.successful.size)
		assertEquals(setOf(101L, 102L, 201L), processed.sourceById.keys)
		assertEquals(setOf(101L, 201L), processed.wrappedSourceById.keys)
		assertEquals("extension.one", processed.wrappedSourceById.getValue(101L).packageName)
		assertEquals(ContentWarning.SAFE, processed.wrappedSourceById.getValue(101L).contentWarning)
		assertEquals(ContentWarning.MIXED, processed.wrappedSourceById.getValue(201L).contentWarning)
	}

	@Test
	fun `duplicate catalogue names are marked across extension packages`() {
		val first = Source(id = 11L, name = "Shared source")
		val unique = Source(id = 12L, name = "Unique source")
		val duplicate = Source(id = 21L, name = "Shared source")

		val processed = processExternalExtensionResults(
			results = listOf(
				LoadResult.Success(Extension("extension.one", ContentWarning.SAFE, listOf(first, unique))),
				LoadResult.Success(Extension("extension.two", ContentWarning.NSFW, listOf(duplicate))),
			),
			successOf = { (it as? LoadResult.Success)?.extension },
			errorOf = { it as? LoadResult.Failure },
			untrustedPackageNameOf = { (it as? LoadResult.Untrusted)?.packageName },
			successSources = { it.sources },
			successPackageName = { it.packageName },
			successContentWarning = { it.contentWarning },
			sourceId = { it.id },
			asCatalogueSource = { source -> source.takeIf { it.isCatalogue } },
			catalogueSourceName = { it.name },
			buildWrappedSource = { source, packageName, warning, hasDuplicateName ->
				WrappedSource(source.id, packageName, warning, hasDuplicateName)
			},
		)

		assertTrue(processed.wrappedSourceById.getValue(11L).hasDuplicateName)
		assertFalse(processed.wrappedSourceById.getValue(12L).hasDuplicateName)
		assertTrue(processed.wrappedSourceById.getValue(21L).hasDuplicateName)
	}

	@Test
	fun `failed and untrusted extensions are isolated from successful sources`() {
		val errors = mutableListOf<LoadResult.Failure>()
		val untrusted = mutableListOf<String>()
		val validSource = Source(id = 42L, name = "Valid source")

		val processed = processExternalExtensionResults(
			results = listOf(
				LoadResult.Success(Extension("extension.valid", ContentWarning.SAFE, listOf(validSource))),
				LoadResult.Failure("extension.broken", "Unsupported extension ABI"),
				LoadResult.Untrusted("extension.untrusted"),
			),
			successOf = { (it as? LoadResult.Success)?.extension },
			errorOf = { it as? LoadResult.Failure },
			untrustedPackageNameOf = { (it as? LoadResult.Untrusted)?.packageName },
			successSources = { it.sources },
			successPackageName = { it.packageName },
			successContentWarning = { it.contentWarning },
			sourceId = { it.id },
			asCatalogueSource = { source -> source.takeIf { it.isCatalogue } },
			catalogueSourceName = { it.name },
			buildWrappedSource = { source, packageName, warning, hasDuplicateName ->
				WrappedSource(source.id, packageName, warning, hasDuplicateName)
			},
			onError = { errors += it },
			onUntrusted = { untrusted += it },
		)

		assertEquals(1, processed.successful.size)
		assertEquals(listOf("extension.broken"), processed.failed.map { it.packageName })
		assertEquals(listOf("extension.untrusted"), processed.untrustedPackages)
		assertEquals(errors, processed.failed)
		assertEquals(untrusted, processed.untrustedPackages)
		assertEquals(setOf(42L), processed.sourceById.keys)
	}

	private data class Extension(
		val packageName: String,
		val contentWarning: ContentWarning,
		val sources: List<Source>,
	)

	private data class Source(
		val id: Long,
		val name: String,
		val isCatalogue: Boolean = true,
	)

	private data class WrappedSource(
		val sourceId: Long,
		val packageName: String,
		val contentWarning: ContentWarning,
		val hasDuplicateName: Boolean,
	)

	private sealed interface LoadResult {
		data class Success(val extension: Extension) : LoadResult
		data class Failure(val packageName: String, val message: String) : LoadResult
		data class Untrusted(val packageName: String) : LoadResult
	}
}
