package org.koitharu.kotatsu.settings.sources.catalog

import androidx.preference.PreferenceManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.core.prefs.AppSettings
import javax.inject.Inject

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class ExtensionStoreRegistryIntegrationTest {

	@get:Rule
	var hiltRule = HiltAndroidRule(this)

	@Inject
	lateinit var registry: ExtensionStoreRegistry

	@Inject
	lateinit var settings: AppSettings

	private val context
		get() = InstrumentationRegistry.getInstrumentation().targetContext

	@Before
	fun setUp() {
		hiltRule.inject()
		clearExtensionStorePreferences()
	}

	@After
	fun tearDown() {
		clearExtensionStorePreferences()
	}

	@Test
	fun registryAndOwnershipSurviveARealDefaultPreferencesRoundTrip() {
		val store = ExtensionStoreRecord(
			id = "instrumentation-store",
			indexUrl = "https://integration.example/repo/index.min.json",
			name = "Integration Store",
			fingerprint = "INTEGRATION-FINGERPRINT",
		)
		val packageName = "org.example.integration.extension"

		assertTrue(registry.add(store).isSuccess)
		registry.setOwner(ExtensionInstallMode.SYSTEM, packageName, store.id)

		// A fresh AppSettings instance reads the same persisted default SharedPreferences.
		val restored = AppSettings(context).extensionStoreRegistryState
		assertEquals(listOf(store), restored.stores)
		assertEquals(store.id, restored.ownerId(ExtensionInstallMode.SYSTEM, packageName))
	}

	@Test
	fun legacyRepositoryOwnershipMigratesAndIsNotRepeated() {
		val packageName = "org.example.legacy.extension"
		val activeUrl = "https://legacy.example/repo/index.min.json"
		PreferenceManager.getDefaultSharedPreferences(context).edit()
			.putStringSet(KEY_MIHON_EXTENSION_REPOS, setOf("$packageName\\t$activeUrl"))
			.commit()
		settings.externalExtensionsRepoUrl = activeUrl

		assertTrue(
			registry.ensureMigrated(
				systemPackages = setOf(packageName),
				sandboxPackages = emptySet(),
			),
		)

		val restored = AppSettings(context)
			.extensionStoreRegistryState
		assertEquals(1, restored.stores.size)
		assertEquals(activeUrl, restored.stores.single().indexUrl)
		assertEquals(
			restored.stores.single().id,
			restored.ownerId(ExtensionInstallMode.SYSTEM, packageName),
		)
		assertTrue(settings.isExtensionStoreMigrationComplete)
		assertFalse(
			registry.ensureMigrated(
				systemPackages = setOf(packageName),
				sandboxPackages = emptySet(),
			),
		)
	}

	private fun clearExtensionStorePreferences() {
		PreferenceManager.getDefaultSharedPreferences(context).edit()
			.remove(KEY_EXTERNAL_EXTENSIONS_REPO_URL)
			.remove(KEY_MIHON_EXTENSION_REPOS)
			.remove(KEY_MIHON_REPO_INFOS)
			.remove(KEY_EXTENSION_STORE_REGISTRY)
			.remove(KEY_EXTENSION_STORE_MIGRATED)
			.commit()
	}

	private companion object {
		const val KEY_EXTERNAL_EXTENSIONS_REPO_URL = "external_extensions_repo_url"
		const val KEY_MIHON_EXTENSION_REPOS = "mihon_extension_repos"
		const val KEY_MIHON_REPO_INFOS = "mihon_repo_infos"
		const val KEY_EXTENSION_STORE_REGISTRY = "extension_store_registry"
		const val KEY_EXTENSION_STORE_MIGRATED = "extension_store_migrated"
	}
}
