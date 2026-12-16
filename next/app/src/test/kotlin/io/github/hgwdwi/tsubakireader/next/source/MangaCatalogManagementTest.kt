package io.github.hgwdwi.tsubakireader.next.source

import io.github.hgwdwi.tsubakireader.next.runtime.MihonContentWarning
import io.github.hgwdwi.tsubakireader.next.runtime.MihonExtensionInfo
import org.junit.Assert.*
import org.junit.Test

class MangaCatalogManagementTest {
    private fun entry(pkg: String, lang: String, version: Long = 2, novel: Boolean = false) =
        MihonExtensionCatalogEntry(pkg, pkg, lang, version, "1.4.$version", "1.4", novel, 1,
            listOf("site-$pkg"), "https://example.org/$pkg.apk", null)
    private val installed = listOf(MihonExtensionInfo("a.zh", "A", 1, "1.4.1", 1.4, "zh",
        MihonContentWarning.SAFE, "A", "/tmp/a.apk"))
    private val entries = listOf(entry("a.zh", "zh-CN"), entry("b.ja", "ja"),
        entry("c.all", "all"), entry("d.zh", "zh", novel = true))

    @Test fun filtersMangaOnlyAndLanguageAndUpdate() {
        val m = MangaCatalogManagement
        assertEquals(listOf("a.zh"), m.filter(entries, "site", MangaCatalogManagement.Language.CHINESE,
            MangaCatalogManagement.InstallFilter.UPDATES, installed).map { it.packageName })
        assertEquals(listOf("b.ja"), m.filter(entries, "", MangaCatalogManagement.Language.JAPANESE,
            MangaCatalogManagement.InstallFilter.NOT_INSTALLED, installed).map { it.packageName })
        assertEquals(3, m.filter(entries, "", MangaCatalogManagement.Language.ALL,
            MangaCatalogManagement.InstallFilter.ALL, installed).size)
    }

    @Test fun repositoryPresetsPinExpectedSigningKeys() {
        assertEquals(MangaCatalogManagement.DEFAULT_SIGNER,
            MangaCatalogManagement.repositoryPreset(MangaCatalogManagement.DEFAULT_INDEX)?.signingFingerprint)
        assertEquals(MangaCatalogManagement.COPY3000_SIGNER,
            MangaCatalogManagement.repositoryPreset(MangaCatalogManagement.COPY3000_INDEX)?.signingFingerprint)
        assertEquals(MangaCatalogManagement.COPY20_SIGNER,
            MangaCatalogManagement.repositoryPreset(MangaCatalogManagement.COPY20_INDEX)?.signingFingerprint)
        assertEquals(3, MangaCatalogManagement.repositoryPresets.size)
        assertNull(MangaCatalogManagement.repositoryPreset("https://example.org/repo/index.json"))
        assertEquals(MangaCatalogManagement.DEFAULT_SIGNER,
            MangaCatalogManagement.repositoryPreset(
                "https://raw.githubusercontent.com/keiyoushi/extensions/repo/repo.json",
            )?.signingFingerprint)
        assertEquals(MangaCatalogManagement.DEFAULT_SIGNER,
            MangaCatalogManagement.repositoryPreset(
                "https://github.com/keiyoushi/extensions/raw/repo/index.pb",
            )?.signingFingerprint)
        assertNull(MangaCatalogManagement.repositoryPreset(
            "https://raw.githubusercontent.com.evil.example/keiyoushi/extensions/repo/index.pb",
        ))
        assertNull(MangaCatalogManagement.repositoryPreset(
            "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.pb?redirect=1",
        ))
        assertNull(MangaCatalogManagement.repositoryPreset(
            "https://raw.githubusercontent.com/someone/extensions/repo/index.pb",
        ))
    }

    @Test fun templateUsesExistingImporterAndStartsDisabled() {
        val bytes = MangaCatalogManagement.singleNativeSource(MangaCatalogManagement.nativeTemplate)
        val (records, invalid) = MangaSourcePackImporter.parse(bytes)
        assertEquals(0, invalid)
        assertFalse(records.single().enabled)
        assertEquals("IMPORTED_UNVERIFIED", records.single().verificationState)
        assertTrue(runCatching { MangaCatalogManagement.singleNativeSource("""{"bookSourceUrl":"https://example.org"}""") }.isFailure)
        assertTrue(runCatching { MangaCatalogManagement.singleNativeSource(
            MangaCatalogManagement.nativeTemplate.replace("https://example.org/", "file:///etc/passwd")) }.isFailure)
    }
}
