package net.pakutoma.jasmine.database

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NgramRuleDropMigrationTest {

    @Test
    fun migration45To46DropsNgramRuleTableIdempotently() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "ngram-rule-drop-migration-${System.nanoTime()}.db"
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(name)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL(
                            """
                            CREATE TABLE ngram_rule (
                                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                                nodeCount INTEGER NOT NULL,
                                adjustment INTEGER NOT NULL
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
            AppDatabase.MIGRATION_45_46.migrate(db)
            assertFalse(tableExists(db, "ngram_rule"))

            // Idempotent when table is already absent.
            AppDatabase.MIGRATION_45_46.migrate(db)
            assertFalse(tableExists(db, "ngram_rule"))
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
