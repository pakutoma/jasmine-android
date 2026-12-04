package net.pakutoma.jasmine.database

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ConversionCleanupMigration51To52Test {

    @Test
    fun migration51To52DropsObsoleteTables() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE candidate_order_override (
                                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                input TEXT NOT NULL,
                                candidate TEXT NOT NULL
                            )
                            """.trimIndent(),
                        )
                        db.execSQL(
                            """
                            CREATE TABLE custom_zero_query_entries (
                                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                lookupKey TEXT NOT NULL,
                                candidate TEXT NOT NULL
                            )
                            """.trimIndent(),
                        )
                        db.execSQL(
                            """
                            CREATE TABLE physical_keyboard_shortcut_items (
                                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                context TEXT NOT NULL,
                                actionId TEXT NOT NULL
                            )
                            """.trimIndent(),
                        )
                        db.execSQL(
                            """
                            INSERT INTO physical_keyboard_shortcut_items (context, actionId)
                            VALUES
                                ('bunsetsu_conversion', 'segment_focus_left'),
                                ('bunsetsu_conversion', 'commit'),
                                ('conversion', 'convert_next'),
                                ('any', 'copy')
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
            assertTrue(AppDatabase.allMigrations().contains(AppDatabase.MIGRATION_51_52))

            AppDatabase.MIGRATION_51_52.migrate(db)
            assertFalse(tableExists(db, "candidate_order_override"))
            assertFalse(tableExists(db, "custom_zero_query_entries"))
            assertEquals(0, countShortcuts(db, "bunsetsu_conversion"))
            assertEquals(1, countShortcuts(db, "conversion"))
            assertEquals(1, countShortcuts(db, "any"))

            // Idempotent when obsolete tables/rows are already absent.
            AppDatabase.MIGRATION_51_52.migrate(db)
            assertFalse(tableExists(db, "candidate_order_override"))
            assertFalse(tableExists(db, "custom_zero_query_entries"))
            assertEquals(0, countShortcuts(db, "bunsetsu_conversion"))
            assertEquals(1, countShortcuts(db, "conversion"))
            assertEquals(1, countShortcuts(db, "any"))
        } finally {
            helper.close()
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

    private fun countShortcuts(db: SupportSQLiteDatabase, contextId: String): Int {
        db.query(
            "SELECT COUNT(*) FROM physical_keyboard_shortcut_items WHERE context = ?",
            arrayOf(contextId),
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }
}
