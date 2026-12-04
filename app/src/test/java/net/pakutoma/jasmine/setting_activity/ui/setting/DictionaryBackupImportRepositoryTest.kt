package net.pakutoma.jasmine.setting_activity.ui.setting

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import net.pakutoma.jasmine.database.AppDatabase
import net.pakutoma.jasmine.ng_word.database.NgWord
import net.pakutoma.jasmine.repository.NgWordRepository
import net.pakutoma.jasmine.repository.UserDictionaryRepository
import net.pakutoma.jasmine.user_dictionary.database.UserWord
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DictionaryBackupImportRepositoryTest {

    private lateinit var database: AppDatabase
    private lateinit var userDictionaryRepository: UserDictionaryRepository
    private lateinit var ngWordRepository: NgWordRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        userDictionaryRepository = UserDictionaryRepository(database.userWordDao())
        ngWordRepository = NgWordRepository(database.ngWordDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun ngWordImportSkipsExistingAndInBatchDuplicatesAndReturnsInsertedCount() = runBlocking {
        val firstBatch = listOf(
            NgWord(yomi = "てすと", tango = "テスト"),
            NgWord(yomi = "てすと", tango = "テスト"),
            NgWord(yomi = "えぬじー", tango = "NG"),
        )
        val firstInserted = ngWordRepository.addNgWords(firstBatch)

        assertEquals(2, firstInserted)
        assertEquals(2, ngWordRepository.getAllNgWords().size)

        val secondBatch = listOf(
            NgWord(yomi = "てすと", tango = "テスト"),
            NgWord(yomi = "えぬじー", tango = "NG"),
            NgWord(yomi = "しんき", tango = "新規"),
        )
        val secondInserted = ngWordRepository.addNgWords(secondBatch)

        assertEquals(1, secondInserted)
        assertEquals(3, ngWordRepository.getAllNgWords().size)

        val reimportSame = ngWordRepository.addNgWords(secondBatch)

        assertEquals(0, reimportSame)
        assertEquals(3, ngWordRepository.getAllNgWords().size)
    }

    @Test
    fun userDictionaryInsertAllReturnsOnlyNewlyInsertedCount() = runBlocking {
        val initialRevision = userDictionaryRepository.conversionRevision
        val firstBatch = listOf(
            UserWord(word = "Jasmine", reading = "じゃすみん", posIndex = 0, posScore = 4000),
            UserWord(word = "Jasmine", reading = "じゃすみん", posIndex = 0, posScore = 4000),
            UserWord(word = "日本語", reading = "にほんご", posIndex = 0, posScore = 4000),
        )
        val firstInserted = userDictionaryRepository.insertAll(firstBatch)

        assertEquals(2, firstInserted)
        assertEquals(2, userDictionaryRepository.allWordsSuspend().size)
        assertEquals(initialRevision + 1, userDictionaryRepository.conversionRevision)

        val duplicateOnlyInserted = userDictionaryRepository.insertAll(firstBatch)
        assertEquals(0, duplicateOnlyInserted)
        assertEquals(2, userDictionaryRepository.allWordsSuspend().size)
        assertEquals(initialRevision + 1, userDictionaryRepository.conversionRevision)

        val mixedBatch = listOf(
            UserWord(word = "Jasmine", reading = "じゃすみん", posIndex = 0, posScore = 4000),
            UserWord(word = "変換", reading = "へんかん", posIndex = 0, posScore = 4000),
        )
        val mixedInserted = userDictionaryRepository.insertAll(mixedBatch)
        assertEquals(1, mixedInserted)
        assertEquals(3, userDictionaryRepository.allWordsSuspend().size)
        assertEquals(initialRevision + 2, userDictionaryRepository.conversionRevision)
    }
}
