package net.pakutoma.jasmine.database

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class InputControlsCleanupMigrationTest {

    @Test
    fun migration50To51DropsRemovedTablesAndPreservesPhysicalShortcuts() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "input-controls-cleanup-migration-${System.nanoTime()}.db"
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `delete_key_flick_delete_targets` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `symbol` TEXT NOT NULL,
                                `sortOrder` INTEGER NOT NULL
                            )
                            """.trimIndent(),
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `shortcut_items` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `typeId` TEXT NOT NULL,
                                `sortOrder` INTEGER NOT NULL
                            )
                            """.trimIndent(),
                        )
                        db.execSQL(
                            """
                            CREATE TABLE IF NOT EXISTS `physical_keyboard_shortcut_items` (
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                `context` TEXT NOT NULL,
                                `keyCode` INTEGER NOT NULL,
                                `scanCode` INTEGER,
                                `ctrl` INTEGER NOT NULL,
                                `shift` INTEGER NOT NULL,
                                `alt` INTEGER NOT NULL,
                                `meta` INTEGER NOT NULL,
                                `actionId` TEXT NOT NULL,
                                `enabled` INTEGER NOT NULL,
                                `sortOrder` INTEGER NOT NULL
                            )
                            """.trimIndent(),
                        )
                    }

                    override fun onUpgrade(
                        db: SupportSQLiteDatabase,
                        oldVersion: Int,
                        newVersion: Int,
                    ) = Unit
                })
                .build(),
        )
        try {
            val db = helper.writableDatabase
            AppDatabase.MIGRATION_50_51.migrate(db)
            assertFalse(tableExists(db, "delete_key_flick_delete_targets"))
            assertFalse(tableExists(db, "shortcut_items"))
            assertTrue(tableExists(db, "physical_keyboard_shortcut_items"))

            // Idempotent when tables are already absent.
            AppDatabase.MIGRATION_50_51.migrate(db)
            assertFalse(tableExists(db, "delete_key_flick_delete_targets"))
            assertFalse(tableExists(db, "shortcut_items"))
            assertTrue(tableExists(db, "physical_keyboard_shortcut_items"))
        } finally {
            helper.close()
            context.deleteDatabase(name)
        }
    }

    private fun tableExists(db: SupportSQLiteDatabase, tableName: String): Boolean {
        db.query(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?",
            arrayOf(tableName),
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }
}
