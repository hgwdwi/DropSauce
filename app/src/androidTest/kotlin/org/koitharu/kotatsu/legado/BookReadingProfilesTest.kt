package org.koitharu.kotatsu.legado

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BookReadingProfilesTest {
    @Test fun isolatedProfilesAndBoundedCapacity() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "book_reading_profiles_test"
        val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        try {
            val store = BookReadingProfiles(prefs)
            val a = BookWallpaperKey.of("source", "a")
            val b = BookWallpaperKey.of("source", "b")
            val global = OnlineNovelReaderPreferences()
            val custom = global.copy(fontSize = 27, breakMinutes = 30, automaticTheme = true)
            assertNull(store.load(a))
            assertTrue(store.save(a, custom))
            assertEquals(custom, store.load(a))
            assertNull(store.load(b))
            assertTrue(store.save(b, global))
            assertEquals(global, store.load(b))
            store.clear(a)
            assertNull(store.load(a))
            assertEquals(global, store.load(b))
            store.clear(b)
            repeat(BookReadingProfiles.LIMIT) {
                assertTrue(store.save(BookWallpaperKey.of("source", it.toString()), global))
            }
            assertFalse(store.save(a, custom))
            assertTrue(store.save(BookWallpaperKey.of("source", "0"), custom))
        } finally { prefs.edit().clear().commit() }
    }
}
