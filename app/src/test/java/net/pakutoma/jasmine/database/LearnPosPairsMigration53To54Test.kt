package net.pakutoma.jasmine.database

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LearnPosPairsMigration53To54Test {

    @Test
    fun migration53To54AddsNullablePosPairsColumnPreservingRows() {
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
                                `isKnownWord` INTEGER NOT NULL DEFAULT 0,
                                `id` INTEGER PRIMARY KEY AUTOINCREMENT
                            )
                            """.trimIndent(),
                        )
                        db.execSQL("CREATE INDEX `index_learn_table_input` ON `learn_table` (`input`)")
                        db.execSQL("CREATE UNIQUE INDEX `index_learn_table_input_out` ON `learn_table` (`input`, `out`)")
                        db.execSQL("CREATE INDEX `index_learn_table_lastUsedAt` ON `learn_table` (`lastUsedAt`)")
                        db.execSQL("CREATE INDEX `index_learn_table_isKnownWord_lastUsedAt` ON `learn_table` (`isKnownWord`, `lastUsedAt`)")
                        db.execSQL(
                            """
                            INSERT INTO `learn_table` (`input`, `out`, `score`, `leftId`, `rightId`, `usageCount`, `lastUsedAt`, `isPhrase`, `isKnownWord`)
                            VALUES
                                ('きしゃ', '貴社', 3000, 1851, 1851, 1, 1000, 0, 1),
                                ('ありがとう', 'ありがとう', 3000, 10, 10, 1, 2000, 0, 1)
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
            assertTrue(AppDatabase.allMigrations().contains(AppDatabase.MIGRATION_53_54))

            AppDatabase.MIGRATION_53_54.migrate(db)

            db.query("SELECT input, out, posPairs FROM learn_table ORDER BY lastUsedAt ASC").use { cursor ->
                assertEquals(2, cursor.count)
                assertTrue(cursor.moveToFirst())
                assertEquals("きしゃ", cursor.getString(0))
                assertEquals("貴社", cursor.getString(1))
                assertNull(cursor.getString(2))
                assertTrue(cursor.moveToNext())
                assertEquals("ありがとう", cursor.getString(0))
                assertEquals("ありがとう", cursor.getString(1))
                assertNull(cursor.getString(2))
            }

            db.execSQL(
                """
                INSERT INTO `learn_table` (`input`, `out`, `score`, `leftId`, `rightId`, `usageCount`, `lastUsedAt`, `isPhrase`, `isKnownWord`, `posPairs`)
                VALUES ('い', 'い', 3000, 20, 20, 2, 3000, 0, 1, '10:10,20:20')
                """.trimIndent(),
            )
            db.query("SELECT posPairs FROM learn_table WHERE input = 'い' AND out = 'い'").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals("10:10,20:20", cursor.getString(0))
            }
        } finally {
            helper.close()
        }
    }
}
