package org.koitharu.kotatsu.comic.source.adapter.customjson

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MangaJsonRegistryTest {
    @get:Rule val folder = TemporaryFolder()

    private val raw = """
        {"schemaVersion":1,"media":"manga-json","name":"Fixture",
         "baseUrl":"https://library.example/","searchEndpoint":"/search","searchParameter":"q",
         "search":{"rows":"items","title":"title","link":"url"},
         "chapters":{"rows":"chapters","title":"name","link":"url"},
         "pages":{"rows":"pages"}}
    """.trimIndent()

    @Test fun createReloadEnableAndRevoke() = runBlocking {
        val registry = MangaJsonRegistry(folder.root)
        val entry = registry.create(raw)
        assertFalse(entry.enabled)
        val reload = MangaJsonRegistry(folder.root)
        assertEquals(entry, reload.list().single())
        val active = reload.setEnabled(entry, true)
        reload.requireEnabled(active)
        assertTrue(reload.adapter(active) { true }.descriptor.enabled)
        val disabled = reload.setEnabled(active, false)
        assertTrue(runCatching { registry.requireEnabled(active) }.isFailure)
        assertTrue(runCatching { reload.adapter(active) { true }.search("book") }.isFailure)
        assertFalse(disabled.enabled)
        reload.remove(disabled)
        assertTrue(registry.list().isEmpty())
    }

    @Test fun duplicateEndpointDoesNotOverwriteExistingSource() {
        val registry = MangaJsonRegistry(folder.root)
        val initial = registry.create(raw)
        assertTrue(runCatching { registry.create(raw.replace("Fixture", "Other")) }.isFailure)
        assertEquals(initial, registry.list().single())
    }

    @Test fun rejectsCrossOriginScriptUnknownFieldsAndPlaceholder() {
        for (invalid in listOf(
            raw.replace("/search\"", "https://outside.example/search\""),
            raw.replace("\"items\"", "\"@js:execute()\""),
            raw.replace("\"media\"", "\"headers\":{},\"media\""),
            raw.replace("library.example", "example.invalid"),
            raw.replace("/search\"", "/search?q=existing\""),
        )) assertTrue(runCatching { MangaJsonConfig.parse(invalid) }.isFailure)
    }

    @Test fun boundedDocumentImportChecksUtf8AndConfiguration() {
        val bytes = ("\uFEFF" + raw).toByteArray(Charsets.UTF_8)
        assertEquals(raw, MangaJsonConfig.readBounded(bytes.inputStream()))
        assertTrue(runCatching {
            MangaJsonConfig.readBounded(ByteArray(MangaJsonConfig.MAX_BYTES + 1).inputStream())
        }.isFailure)
        assertTrue(runCatching {
            MangaJsonConfig.readBounded(byteArrayOf(0xC3.toByte(), 0x28).inputStream())
        }.isFailure)
        assertTrue(runCatching {
            MangaJsonConfig.readBounded("{}".byteInputStream())
        }.isFailure)
    }

    @Test fun staleEntryCannotRemoveChangedSource() {
        val registry = MangaJsonRegistry(folder.root)
        val entry = registry.create(raw)
        val active = registry.setEnabled(entry, true)
        assertTrue(runCatching { registry.remove(entry) }.isFailure)
        assertEquals(active, registry.list().single())
    }
}
