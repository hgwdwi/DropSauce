package org.koitharu.kotatsu.settings.sources.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class ExtensionStoreRegistryTest {

	@Test
	fun `registry state survives the same JSON round trip used by app preferences`() {
		val state = ExtensionStoreRegistryState(
			stores = listOf(
				ExtensionStoreRecord(
					id = "keiyoushi",
					indexUrl = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.pb",
					name = "Keiyoushi",
					shortName = "K",
					fingerprint = "ABCD1234",
					website = "https://keiyoushi.github.io/",
					discord = "https://discord.gg/example",
				),
				ExtensionStoreRecord(
					id = "community",
					indexUrl = "https://community.example/index.min.json",
					name = "Community",
					enabled = false,
				),
			),
			ownerships = listOf(
				ExtensionStoreOwnership(ExtensionInstallMode.SYSTEM, PACKAGE, "keiyoushi"),
				ExtensionStoreOwnership(ExtensionInstallMode.SANDBOX, "example.novel", "community"),
			),
		)

		// AppSettings persists this exact model with Json { ignoreUnknownKeys = true }.
		val json = Json { ignoreUnknownKeys = true }
		val restored = json.decodeFromString<ExtensionStoreRegistryState>(json.encodeToString(state))

		assertEquals(state, restored)
		assertEquals(listOf("keiyoushi", "community"), restored.stores.map { it.id })
		assertEquals(2, restored.ownerships.size)
		assertFalse(restored.stores.last().enabled)
	}

	@Test
	fun `registry state reads older preference payloads with omitted ownerships`() {
		val json = Json { ignoreUnknownKeys = true }
		val restored = json.decodeFromString<ExtensionStoreRegistryState>(
			"""{"stores":[{"id":"legacy","indexUrl":"https://legacy.example/repo/index.min.json","name":"Legacy"}]}""",
		)

		assertEquals(listOf("legacy"), restored.stores.map { it.id })
		assertTrue(restored.stores.single().enabled)
		assertTrue(restored.ownerships.isEmpty())
	}

	@Test
	fun `registry state ignores fields written by a newer app version`() {
		val json = Json { ignoreUnknownKeys = true }
		val restored = json.decodeFromString<ExtensionStoreRegistryState>(
			"""{"stores":[],"ownerships":[],"futureSchemaVersion":2}""",
		)

		assertTrue(restored.stores.isEmpty())
		assertTrue(restored.ownerships.isEmpty())
	}

	@Test
	fun `duplicate normalized urls and fingerprints are rejected`() {
		val first = store(id = "one", url = "https://example.com/repo/index.min.json", fingerprint = "abc")
		val state = ExtensionStoreRegistryState(stores = listOf(first))

		assertTrue(state.containsStoreUrl("https://example.com/repo/"))
		assertTrue(
			state.add(store(id = "two", url = "https://example.com/repo/", fingerprint = "def")).isFailure,
		)
		assertTrue(
			state.add(store(id = "three", url = "https://other.example/repo", fingerprint = "ABC")).isFailure,
		)
	}

	@Test
	fun `system and sandbox ownership stay independent for the same package`() {
		val state = ExtensionStoreRegistryState(stores = listOf(store("one"), store("two")))
			.setOwner(ExtensionInstallMode.SYSTEM, PACKAGE, "one")
			.setOwner(ExtensionInstallMode.SANDBOX, PACKAGE, "two")

		assertEquals("one", state.ownerId(ExtensionInstallMode.SYSTEM, PACKAGE))
		assertEquals("two", state.ownerId(ExtensionInstallMode.SANDBOX, PACKAGE))
	}

	@Test
	fun `removing a store also removes its ownerships`() {
		val owned = ExtensionStoreRegistryState(stores = listOf(store("one")))
			.setOwner(ExtensionInstallMode.SYSTEM, PACKAGE, "one")
			.setOwner(ExtensionInstallMode.SANDBOX, PACKAGE, "one")

		val removed = owned.removeStore("one")

		assertTrue(removed.stores.isEmpty())
		assertNull(removed.ownerId(ExtensionInstallMode.SYSTEM, PACKAGE))
		assertNull(removed.ownerId(ExtensionInstallMode.SANDBOX, PACKAGE))
	}

	@Test
	fun `legacy disabled stores and their ownerships are discarded`() {
		val legacy = ExtensionStoreRegistryState(stores = listOf(store("one").copy(enabled = false)))
			.setOwner(ExtensionInstallMode.SYSTEM, PACKAGE, "one")

		val cleaned = legacy.cleanupDisabledStores()

		assertTrue(cleaned.stores.isEmpty())
		assertTrue(cleaned.ownerships.isEmpty())
	}

	@Test
	fun `moving stores changes their persisted order`() {
		val state = ExtensionStoreRegistryState(stores = listOf(store("one"), store("two"), store("three")))
			.move(fromIndex = 2, toIndex = 0)

		assertEquals(listOf("three", "one", "two"), state.stores.map { it.id })
	}

	@Test
	fun `editing changes the existing store without creating another record`() {
		val state = ExtensionStoreRegistryState(stores = listOf(store("one")))
			.setOwner(ExtensionInstallMode.SYSTEM, PACKAGE, "one")

		val edited = state.editStore(
			"one",
			store("different-id", url = "https://new.example/repo", fingerprint = "new-key"),
		).getOrThrow()

		assertEquals(1, edited.stores.size)
		assertEquals("one", edited.stores.single().id)
		assertEquals(normalizeExtensionStoreUrl("https://new.example/repo"), edited.stores.single().indexUrl)
		assertEquals("one", edited.ownerId(ExtensionInstallMode.SYSTEM, PACKAGE))
	}

	@Test
	fun `editing cannot duplicate another configured store`() {
		val state = ExtensionStoreRegistryState(stores = listOf(store("one"), store("two")))

		assertTrue(state.editStore("one", store("replacement", url = store("two").indexUrl)).isFailure)
	}

	@Test
	fun `removing an owner does not affect the other installation mode`() {
		val state = ExtensionStoreRegistryState(stores = listOf(store("one"), store("two")))
			.setOwner(ExtensionInstallMode.SYSTEM, PACKAGE, "one")
			.setOwner(ExtensionInstallMode.SANDBOX, PACKAGE, "two")
			.removeOwner(ExtensionInstallMode.SYSTEM, PACKAGE)

		assertNull(state.ownerId(ExtensionInstallMode.SYSTEM, PACKAGE))
		assertEquals("two", state.ownerId(ExtensionInstallMode.SANDBOX, PACKAGE))
	}

	@Test
	fun `reconciling installed packages removes stale ownership and its disabled store`() {
		val state = ExtensionStoreRegistryState(stores = listOf(store("one").copy(enabled = false)))
			.setOwner(ExtensionInstallMode.SYSTEM, PACKAGE, "one")

		val reconciled = state.reconcileOwnerships(systemPackages = emptySet(), sandboxPackages = emptySet())

		assertTrue(reconciled.ownerships.isEmpty())
		assertTrue(reconciled.stores.isEmpty())
	}

	@Test
	fun `legacy single store and package urls migrate without guessing missing packages`() {
		val activeUrl = "https://active.example/repo/index.min.json"
		val historicalUrl = "https://old.example/repo/index.min.json"

		val state = migrateLegacyExtensionStores(
			activeUrl = activeUrl,
			legacyOwners = mapOf(
				PACKAGE to activeUrl,
				"old.extension" to historicalUrl,
				"missing.extension" to historicalUrl,
			),
			systemPackages = setOf(PACKAGE, "old.extension"),
			sandboxPackages = setOf(PACKAGE),
			repoInfos = emptyList(),
		)

		assertEquals(1, state.stores.size)
		assertEquals(normalizeExtensionStoreUrl(activeUrl), state.stores.single().indexUrl)
		assertEquals(
			state.stores.first { it.indexUrl == normalizeExtensionStoreUrl(activeUrl) }.id,
			state.ownerId(ExtensionInstallMode.SYSTEM, PACKAGE),
		)
		assertEquals(state.stores.single().id, state.ownerId(ExtensionInstallMode.SANDBOX, PACKAGE))
		assertNull(state.ownerId(ExtensionInstallMode.SYSTEM, "old.extension"))
		assertNull(state.ownerId(ExtensionInstallMode.SYSTEM, "missing.extension"))
	}

	private fun store(
		id: String,
		url: String = "https://$id.example/repo/index.min.json",
		fingerprint: String? = id,
	) = ExtensionStoreRecord(
		id = id,
		indexUrl = normalizeExtensionStoreUrl(url),
		name = id,
		fingerprint = fingerprint,
	)

	private companion object {
		const val PACKAGE = "eu.kanade.tachiyomi.extension.en.mangafire"
	}
}
