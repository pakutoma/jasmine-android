package net.pakutoma.jasmine.database

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LearnKnownUnknownMigration52To53Test {

    @Test
    fun migration52To53AddsIsKnownWordColumnAndCompositeIndexPreservingRows() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(null)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE `learn_table` (
                                `input` TEXT NOT NULL,
                                `out` TEXT NOT NULL,
                                `score` INTEGER NOT NULL,
                                `leftId` INTEGER,
                                `rightId` INTEGER,
                                `usageCount` INTEGER NOT NULL,
                                `lastUsedAt` INTEGER NOT NULL,
                                `isPhrase` INTEGER NOT NULL,
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT
                            )
                            """.trimIndent(),
                        )
                        db.execSQL("CREATE INDEX `index_learn_table_input` ON `learn_table` (`input`)")
                        db.execSQL("CREATE UNIQUE INDEX `index_learn_table_input_out` ON `learn_table` (`input`, `out`)")
                        db.execSQL("CREATE INDEX `index_learn_table_lastUsedAt` ON `learn_table` (`lastUsedAt`)")
                        db.execSQL(
                            """
                            INSERT INTO `learn_table` (`input`, `out`, `score`, `leftId`, `rightId`, `usageCount`, `lastUsedAt`, `isPhrase`)
                            VALUES
                                ('きしゃ', '貴社', 3000, 1851, 1851, 1, 1000, 0),
                                ('しうんすみか', '紫雲清夏', 3000, 1851, 1851, 1, 2000, 1)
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
            assertTrue(AppDatabase.allMigrations().contains(AppDatabase.MIGRATION_52_53))

            AppDatabase.MIGRATION_52_53.migrate(db)

            assertTrue(indexExists(db, "index_learn_table_isKnownWord_lastUsedAt"))

            // 既存行が保持され、isKnownWord のデフォルト値が 0 であること
            db.query("SELECT input, out, isKnownWord, lastUsedAt FROM learn_table ORDER BY lastUsedAt ASC").use { cursor ->
                assertEquals(2, cursor.count)
                assertTrue(cursor.moveToFirst())
                assertEquals("きしゃ", cursor.getString(0))
                assertEquals("貴社", cursor.getString(1))
                assertEquals(0, cursor.getInt(2))
                assertTrue(cursor.moveToNext())
                assertEquals("しうんすみか", cursor.getString(0))
                assertEquals("紫雲清夏", cursor.getString(1))
                assertEquals(0, cursor.getInt(2))
            }

            // 移行後に既知語 (isKnownWord = 1) を挿入できること
            db.execSQL(
                """
                INSERT INTO `learn_table` (`input`, `out`, `score`, `leftId`, `rightId`, `usageCount`, `lastUsedAt`, `isPhrase`, `isKnownWord`)
                VALUES ('きしゃ', '記者', 3000, 1851, 1851, 1, 3000, 0, 1)
                """.trimIndent(),
            )
            db.query("SELECT COUNT(*) FROM learn_table WHERE isKnownWord = 1").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(1, cursor.getInt(0))
            }
        } finally {
            helper.close()
        }
    }

    private fun indexExists(db: SupportSQLiteDatabase, indexName: String): Boolean {
        db.query(
            "SELECT name FROM sqlite_master WHERE type = 'index' AND name = ?",
            arrayOf(indexName),
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }
}
