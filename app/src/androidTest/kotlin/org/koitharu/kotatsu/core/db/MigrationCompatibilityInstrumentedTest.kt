package org.koitharu.kotatsu.core.db

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class MigrationCompatibilityInstrumentedTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun registeredMigrationsAreContinuous() {
        val migrations = getDatabaseMigrations(context)
        assertEquals((1 until DATABASE_VERSION).map { it to it + 1 },
            migrations.map { it.startVersion to it.endVersion })
        assertEquals(40, DATABASE_VERSION)
    }

    private fun open(name: String): MangaDatabase = Room.databaseBuilder(
        context, MangaDatabase::class.java, name,
    ).addMigrations(*getDatabaseMigrations(context))
        .addCallback(DatabasePrePopulateCallback(context.resources))
        .build()

    private fun scalar(db: SupportSQLiteDatabase, sql: String): Long =
        db.query(sql).use { cursor ->
            check(cursor.moveToFirst())
            cursor.getLong(0)
        }

    private fun triggerSql(db: SupportSQLiteDatabase, name: String): String? =
        db.query("SELECT sql FROM sqlite_master WHERE type='trigger' AND name=?", arrayOf<Any>(name))
            .use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }

    /**
     * V39→40 only changes triggers. Use a disposable V40 table layout marked V39
     * with representative legacy triggers; this is not an authentic historical schema export.
     */
    @Test fun version39TriggerFixtureReopensWithoutLosingData() {
        val name = "rc19-migration-fixture-${UUID.randomUUID()}.db"
        try {
            val initial = open(name)
            try {
                val db = initial.openHelper.writableDatabase
                db.execSQL("INSERT INTO favourite_categories (category_id, created_at, sort_key, title, `order`, track, download_new_chapters, show_in_lib, deleted_at) VALUES (901,123,42,'Migration fixture','NEWEST',0,0,1,0)")
                db.execSQL("DROP TRIGGER IF EXISTS sync_favourite_categories_upd")
                db.execSQL("CREATE TRIGGER sync_favourite_categories_upd AFTER UPDATE ON favourite_categories BEGIN SELECT 1; END")
                db.execSQL("CREATE TRIGGER sync_rc19_legacy AFTER UPDATE ON favourite_categories BEGIN SELECT 2; END")
                db.execSQL("CREATE TRIGGER syncXrc19_keep AFTER UPDATE ON favourite_categories BEGIN SELECT 3; END")
                assertNotNull(triggerSql(db, "sync_rc19_legacy"))
                assertEquals(1L, scalar(db, "SELECT COUNT(*) FROM favourite_categories WHERE category_id=901 AND title='Migration fixture' AND created_at=123 AND sort_key=42"))
                db.version = 39
            } finally {
                initial.close()
            }

            val reopened = open(name)
            try {
                val db = reopened.openHelper.writableDatabase
                assertEquals(40, db.version)
                assertEquals(1L, scalar(db, "SELECT COUNT(*) FROM favourite_categories WHERE category_id=901 AND title='Migration fixture' AND created_at=123 AND sort_key=42"))
                assertNull(triggerSql(db, "sync_rc19_legacy"))
                assertNotNull(triggerSql(db, "syncXrc19_keep"))
                assertTrue(requireNotNull(triggerSql(db, "sync_favourite_categories_upd")).contains("sync_rows"))
                val oldVersion = scalar(db, "SELECT v FROM sync_rows WHERE tbl='favourite_categories' AND pk='901'")
                db.execSQL("UPDATE favourite_categories SET title='Renamed fixture' WHERE category_id=901")
                assertTrue(scalar(db, "SELECT v FROM sync_rows WHERE tbl='favourite_categories' AND pk='901'") > oldVersion)
                assertEquals(1L, scalar(db, "SELECT COUNT(*) FROM favourite_categories WHERE category_id=901 AND title='Renamed fixture'"))
            } finally {
                reopened.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }
}
