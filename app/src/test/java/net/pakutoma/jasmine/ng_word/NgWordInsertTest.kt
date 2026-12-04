package net.pakutoma.jasmine.ng_word

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import net.pakutoma.jasmine.R
import net.pakutoma.jasmine.ng_word.database.NgWord
import net.pakutoma.jasmine.ng_word.database.NgWordDao
import net.pakutoma.jasmine.ng_word.ui.NgWordFragment
import net.pakutoma.jasmine.ng_word.ui.NgWordInsertResult
import net.pakutoma.jasmine.ng_word.ui.NgWordViewModel
import net.pakutoma.jasmine.repository.NgWordRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class NgWordInsertTest {

    @Test
    fun addNgWord_returnsFalseAndSkipsInsertWhenDuplicateExists() = runTest {
        val dao = FakeNgWordDao()
        val repository = NgWordRepository(dao)

        assertTrue(repository.addNgWord(yomi = "てすと", tango = "テスト"))
        assertFalse(repository.addNgWord(yomi = "てすと", tango = "テスト"))
        assertTrue(repository.addNgWord(yomi = "てすと", tango = "別語"))

        assertEquals(2, dao.getAll().size)
        assertEquals(1, dao.getAll().count { it.yomi == "てすと" && it.tango == "テスト" })
    }

    @Test
    fun viewModelInsert_returnsInsertedThenDuplicateAndUpdatesLiveData() = runTest {
        val dao = FakeNgWordDao()
        val viewModel = NgWordViewModel(NgWordRepository(dao))

        val firstResult = viewModel.insert(yomi = "てすと", tango = "テスト")
        assertEquals(NgWordInsertResult.Inserted, firstResult)
        assertEquals(listOf("テスト"), viewModel.allNgWords.value?.map { it.tango })

        val duplicateResult = viewModel.insert(yomi = "てすと", tango = "テスト")
        assertEquals(NgWordInsertResult.Duplicate, duplicateResult)
        assertEquals(listOf("テスト"), viewModel.allNgWords.value?.map { it.tango })
    }

    @Test
    fun formatRegisteredMessage_includesClosingJapaneseBracket() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        assertEquals(
            "「テスト」 を登録しました。",
            NgWordFragment.formatRegisteredMessage("テスト", " を登録しました。"),
        )
        assertEquals(
            "「テスト」${context.getString(R.string.is_registered_string)}",
            NgWordFragment.formatRegisteredMessage(
                "テスト",
                context.getString(R.string.is_registered_string),
            ),
        )
    }
}

private class FakeNgWordDao(
    private val entries: MutableList<NgWord> = mutableListOf(),
) : NgWordDao {
    private var nextId = 1

    override suspend fun getAll(): List<NgWord> = entries.sortedByDescending { it.id }

    override fun getAllFlow(): Flow<List<NgWord>> = flowOf(entries.sortedByDescending { it.id })

    override suspend fun find(yomi: String, tango: String): NgWord? =
        entries.firstOrNull { it.yomi == yomi && it.tango == tango }

    override suspend fun getByYomi(yomi: String): List<NgWord> =
        entries.filter { it.yomi == yomi }.sortedByDescending { it.id }

    override suspend fun findCommonPrefixes(searchYomi: String): List<NgWord> =
        entries.filter { searchYomi.startsWith(it.yomi) }.sortedByDescending { it.yomi.length }

    override suspend fun insert(entity: NgWord): Long {
        val id = if (entity.id == 0) nextId++ else entity.id
        entries.removeAll { it.id == id }
        entries.add(entity.copy(id = id))
        return id.toLong()
    }

    override suspend fun insertAll(entities: List<NgWord>): List<Long> =
        entities.map { insert(it) }

    override suspend fun delete(entity: NgWord) {
        entries.removeAll { it.id == entity.id }
    }

    override suspend fun deleteAll() {
        entries.clear()
    }
}
