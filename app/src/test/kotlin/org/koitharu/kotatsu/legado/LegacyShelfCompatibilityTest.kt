package org.koitharu.kotatsu.legado

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LegacyShelfCompatibilityTest {
    @get:Rule val folder = TemporaryFolder()

    // Deliberately independent of the current Entry serializer.
    private fun legacyEntry(extra: String = "") = """{"sourceUrl":"https://example.invalid","sourceFingerprint":"${"a".repeat(64)}","bookUrl":"https://example.invalid/book/1","title":"旧版の本","author":"Author","addedAt":123$extra}"""
    private fun fixture(entry: String, version: Int = 1): File =
        File(folder.root, "online-shelf-v1.json").apply {
            writeText("""{"version":$version,"entries":[$entry]}""")
        }

    @Serializable
    private data class OldEntry(val sourceUrl: String, val sourceFingerprint: String,
        val bookUrl: String, val title: String, val author: String? = null,
        val addedAt: Long, val group: String? = null)

    @Serializable
    private data class OldRegistry(val version: Int = 1, val entries: List<OldEntry>)

    @Test fun literalLegacyRegistryLoadsWithoutRewritingBytes() {
        val file = fixture(legacyEntry())
        val original = file.readBytes()
        val entry = OnlineNovelShelfStore(folder.root).list().single()
        assertEquals("旧版の本", entry.title)
        assertEquals(123L, entry.addedAt)
        assertNull(entry.group)
        assertTrue(entry.labels.isEmpty())
        assertArrayEquals(original, file.readBytes())
    }

    @Test fun emptyLabelsRemainReadableByOldStrictSchemaButNonemptyLabelsDoNot() {
        val file = fixture(legacyEntry(",\"group\":\"Reading\""))
        val store = OnlineNovelShelfStore(folder.root)
        val entry = store.list().single()
        assertTrue(store.setGroup(entry.sourceUrl, entry.bookUrl, "Updated"))
        assertEquals("Updated", Json.decodeFromString<OldRegistry>(file.readText()).entries.single().group)
        assertTrue(store.editLabelBatch(store.list().toSet(), "Fantasy", true))
        assertEquals(listOf("Fantasy"), store.list().single().labels)
        assertTrue(runCatching { Json.decodeFromString<OldRegistry>(file.readText()) }.isFailure)
        assertTrue(store.editLabelBatch(store.list().toSet(), "Fantasy", false))
        assertEquals("Updated", Json.decodeFromString<OldRegistry>(file.readText()).entries.single().group)
    }

    @Test fun unsupportedRegistryVersionCannotBeOverwrittenByMutation() {
        val file = fixture(legacyEntry(), version = 2)
        val bytes = file.readBytes()
        val store = OnlineNovelShelfStore(folder.root)
        assertTrue(runCatching { store.list() }.isFailure)
        assertTrue(runCatching { store.setGroup("https://example.invalid", "https://example.invalid/book/1", "Other") }.isFailure)
        assertArrayEquals(bytes, file.readBytes())
    }
}
