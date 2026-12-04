package net.pakutoma.jasmine.backup

import android.app.Application
import android.app.backup.FullBackupDataOutput
import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.preference.PreferenceManager
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.database.AppDatabase
import net.pakutoma.jasmine.setting_activity.AppPreference
import net.pakutoma.jasmine.setting_activity.ui.setting.SettingSearchIndex
import net.pakutoma.jasmine.user_dictionary.database.UserWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class UserDictionaryBackupStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        PreferenceManager.getDefaultSharedPreferences(context).edit().clear().commit()
        AppPreference.init(context)
    }

    @Test
    fun prepareAndRestoreRoundTripsUserWordsAndCleansUpSnapshot() = runBlocking {
        val filesDir = tempFolder.newFolder("files")
        val sourceWords = listOf(
            UserWord(id = 1, word = "茉莉花", reading = "じゃすみん", posIndex = 0, posScore = 4000),
            UserWord(id = 2, word = "テスト語", reading = "てすと", posIndex = 1, posScore = 5000),
        )

        val prepared = UserDictionaryBackupStore.prepareForBackup(
            filesDir = filesDir,
            includeUserDictionary = true,
            wordsProvider = { sourceWords },
        )
        assertTrue(prepared)
        assertTrue(UserDictionaryBackupStore.snapshotFile(filesDir).isFile)

        val restored = mutableListOf<UserWord>()
        val restoredCount = UserDictionaryBackupStore.restoreFromBackup(
            filesDir = filesDir,
            insertWords = { words -> restored.addAll(words) },
        )

        assertEquals(2, restoredCount)
        assertEquals(
            listOf(
                UserWord(id = 0, word = "茉莉花", reading = "じゃすみん", posIndex = 0, posScore = 4000),
                UserWord(id = 0, word = "テスト語", reading = "てすと", posIndex = 1, posScore = 5000),
            ),
            restored,
        )
        assertFalse(UserDictionaryBackupStore.snapshotFile(filesDir).exists())
    }

    @Test
    fun optOutDeletesExistingSnapshotAndSkipsBackupExport() = runBlocking {
        val filesDir = tempFolder.newFolder("files")
        UserDictionaryBackupStore.prepareForBackup(
            filesDir = filesDir,
            includeUserDictionary = true,
            wordsProvider = {
                listOf(UserWord(word = "秘密語", reading = "ひみつ", posIndex = 0, posScore = 4000))
            },
        )
        assertTrue(UserDictionaryBackupStore.snapshotFile(filesDir).isFile)

        var providerCalled = false
        val prepared = UserDictionaryBackupStore.prepareForBackup(
            filesDir = filesDir,
            includeUserDictionary = false,
            wordsProvider = {
                providerCalled = true
                emptyList()
            },
        )

        assertFalse(prepared)
        assertFalse(providerCalled)
        assertFalse(UserDictionaryBackupStore.snapshotFile(filesDir).exists())
    }

    @Test
    fun malformedBackupSnapshotIsIgnoredAndDeleted() = runBlocking {
        val filesDir = tempFolder.newFolder("files")
        val target = UserDictionaryBackupStore.snapshotFile(filesDir)
        target.parentFile?.mkdirs()
        target.writeText("{not valid json", Charsets.UTF_8)

        var insertCalled = false
        val count = UserDictionaryBackupStore.restoreFromBackup(
            filesDir = filesDir,
            insertWords = { insertCalled = true },
        )

        assertEquals(0, count)
        assertFalse(insertCalled)
        assertFalse(target.exists())
    }

    @Test
    fun backupRulesExcludeUserDictionaryFromCloudBackupAndAllowDeviceTransfer() {
        val prefsOnly = listOf(
            "sharedpref" to "net.pakutoma.jasmine_preferences.xml",
        )
        val prefsAndUserDict = prefsOnly + (
            "file" to UserDictionaryBackupStore.BACKUP_RELATIVE_PATH
            )

        assertEquals(prefsOnly, parseIncludeRules(R.xml.backup_rules))
        assertEquals(prefsOnly, parseIncludeRules(R.xml.data_extraction_rules, section = "cloud-backup"))
        assertEquals(prefsAndUserDict, parseIncludeRules(R.xml.data_extraction_rules, section = "device-transfer"))
    }

    @Test
    fun optOutPreferenceDefaultsToTrueAndIsSearchable() {
        assertTrue(AppPreference.backup_user_dictionary_preference)
        AppPreference.backup_user_dictionary_preference = false
        assertFalse(AppPreference.backup_user_dictionary_preference)

        val keys = SettingSearchIndex.searchable(context).map { it.key }.toSet()
        assertTrue(AppPreference.BACKUP_USER_DICTIONARY_KEY in keys)
    }

    @Test
    fun manifestDeclaresFullBackupOnlyWithJasmineBackupAgent() {
        val appInfo = context.packageManager.getApplicationInfo(context.packageName, 0)
        assertTrue(
            "android:fullBackupOnly=\"true\" must be set so Auto Backup invokes onFullBackup",
            (appInfo.flags and ApplicationInfo.FLAG_FULL_BACKUP_ONLY) != 0,
        )
        assertEquals(
            JasmineBackupAgent::class.java.name,
            appInfo.backupAgentName,
        )
    }

    @Test
    fun backupAgentExportsAndRestoresWithoutHiltApplication() = runBlocking {
        // Verify we are running under a plain android.app.Application (restricted mode simulation)
        assertEquals(Application::class.java, context.applicationContext::class.java)

        val dbName = "backup_agent_test_${System.nanoTime()}.db"
        fun openTestDb(ctx: Context): AppDatabase = Room
            .databaseBuilder(ctx, AppDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()

        // Seed source database with user dictionary entries
        val seedDb = openTestDb(context)
        try {
            seedDb.userWordDao().insertAll(
                listOf(
                    UserWord(word = "茉莉花", reading = "じゃすみん", posIndex = 0, posScore = 4000),
                    UserWord(word = "変換語", reading = "へんかんご", posIndex = 1, posScore = 5000),
                )
            )
        } finally {
            seedDb.close()
        }

        var exportedJsonDuringBackup: String? = null
        val backupAgent = object : JasmineBackupAgent() {
            fun attach(base: Context) = attachBaseContext(base)
            override fun openDatabase(context: Context): AppDatabase = openTestDb(context)
            override fun performSuperFullBackup(data: FullBackupDataOutput?) {
                val snapshot = UserDictionaryBackupStore.snapshotFile(filesDir)
                assertTrue("Snapshot must exist during super.onFullBackup", snapshot.isFile)
                exportedJsonDuringBackup = snapshot.readText(Charsets.UTF_8)
            }
        }
        backupAgent.attach(context)
        backupAgent.onFullBackup(null)

        assertTrue(!exportedJsonDuringBackup.isNullOrBlank())
        assertFalse(
            "Snapshot must be cleaned up after onFullBackup",
            UserDictionaryBackupStore.snapshotFile(context.filesDir).exists(),
        )

        // Clear database and place restored snapshot, then invoke onRestoreFinished
        val clearDb = openTestDb(context)
        try {
            clearDb.userWordDao().deleteAll()
            assertTrue(clearDb.userWordDao().getAllSuspend().isEmpty())
        } finally {
            clearDb.close()
        }

        val snapshotFile = UserDictionaryBackupStore.snapshotFile(context.filesDir)
        snapshotFile.parentFile?.mkdirs()
        snapshotFile.writeText(requireNotNull(exportedJsonDuringBackup), Charsets.UTF_8)

        backupAgent.onRestoreFinished()

        assertFalse(
            "Snapshot must be deleted after onRestoreFinished",
            snapshotFile.exists(),
        )
        val verifyDb = openTestDb(context)
        try {
            val restored = verifyDb.userWordDao().getAllSuspend()
                .map { Triple(it.word, it.reading, it.posScore) }
                .toSet()
            assertEquals(
                setOf(
                    Triple("茉莉花", "じゃすみん", 4000),
                    Triple("変換語", "へんかんご", 5000),
                ),
                restored,
            )
        } finally {
            verifyDb.close()
            context.deleteDatabase(dbName)
        }
    }

    private fun parseIncludeRules(xmlRes: Int, section: String? = null): List<Pair<String, String>> {
        val parser = context.resources.getXml(xmlRes)
        val includes = mutableListOf<Pair<String, String>>()
        var inSection = section == null
        parser.use {
            while (parser.eventType != XmlPullParser.END_DOCUMENT) {
                when (parser.eventType) {
                    XmlPullParser.START_TAG -> {
                        if (section != null && parser.name == section) {
                            inSection = true
                        } else if (inSection && parser.name == "include") {
                            val domain = parser.getAttributeValue(null, "domain").orEmpty()
                            val path = parser.getAttributeValue(null, "path").orEmpty()
                            includes += domain to path
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        if (section != null && parser.name == section) {
                            inSection = false
                        }
                    }
                }
                parser.next()
            }
        }
        return includes
    }
}
