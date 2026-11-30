package org.koitharu.kotatsu.backup.local.domain

import org.junit.Assert.*
import org.junit.Test

class BackupScopeTest {
    @Test fun defaultScopeExcludesArbitrarySourcePreferencesAndGeneralSettings() {
        assertFalse(BackupSection.SOURCE_SETTINGS in BackupScope.default)
        assertFalse(BackupSection.SETTINGS in BackupScope.default)
        assertFalse(BackupSection.INDEX in BackupScope.default)
        assertTrue(BackupSection.BOOKMARKS in BackupScope.default)
        assertEquals(BackupSection.INDEX, BackupScope.ordered(BackupScope.default).first())
    }

    @Test fun dependenciesAreAddedAndRemovingParentRemovesDependent() {
        val scope = BackupScope.normalize(setOf(BackupSection.FAVOURITES, BackupSection.STATS))
        assertEquals(setOf(BackupSection.FAVOURITES, BackupSection.CATEGORIES,
            BackupSection.STATS, BackupSection.HISTORY), scope)
        assertEquals(setOf(BackupSection.FAVOURITES, BackupSection.CATEGORIES),
            BackupScope.toggle(scope, BackupSection.HISTORY))
        assertEquals(emptySet<BackupSection>(),
            BackupScope.toggle(setOf(BackupSection.FAVOURITES, BackupSection.CATEGORIES), BackupSection.CATEGORIES))
    }

    @Test fun invalidOrEmptyExportScopeFailsClosed() {
        assertThrows(IllegalArgumentException::class.java) { BackupScope.parse(listOf("UNKNOWN")) }
        assertThrows(IllegalArgumentException::class.java) { BackupScope.parse(listOf("SOURCE_SETTINGS")) }
        assertThrows(IllegalArgumentException::class.java) { BackupScope.ordered(emptySet()) }
        assertEquals(setOf(BackupSection.SETTINGS), BackupScope.parse(listOf("SETTINGS")))
    }
}
