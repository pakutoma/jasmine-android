package net.pakutoma.jasmine.update

import android.app.Application
import android.content.res.Resources
import android.database.sqlite.SQLiteConstraintException
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import net.pakutoma.jasmine.learning.database.LearnDao
import net.pakutoma.jasmine.learning.database.LearnEntity
import net.pakutoma.jasmine.learning.database.LearnEntryKey
import net.pakutoma.jasmine.learning.model.LearnResult
import net.pakutoma.jasmine.repository.LearnRepository
import net.pakutoma.jasmine.repository.LearnUpdateResult
import net.pakutoma.jasmine.repository.UserDictionaryRepository
import net.pakutoma.jasmine.setting_activity.ui.user_dictionary.UserDictionaryViewModel
import net.pakutoma.jasmine.setting_activity.ui.user_dictionary.UserWordUpdateResult
import net.pakutoma.jasmine.user_dictionary.database.UserWord
import net.pakutoma.jasmine.user_dictionary.database.UserWordDao
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class UserDictionarySafeUpdateTest {

    @Test
    fun learnUpdateSafely_returnsDuplicateOnlyForDifferentItemWithSameKey() = runTest {
        val dao = FakeLearnDao(
            mutableListOf(
                LearnEntity(id = 1, input = "x", out = "y"),
                LearnEntity(id = 2, input = "a", out = "b")
            )
        )
        val repository = LearnRepository(dao)

        val duplicateResult = repository.updateSafely(
            LearnEntity(id = 2, input = "x", out = "y")
        )
        val sameItemResult = repository.updateSafely(
            LearnEntity(id = 1, input = "x", out = "y")
        )

        assertEquals(LearnUpdateResult.Duplicate, duplicateResult)
        assertEquals(LearnUpdateResult.Updated, sameItemResult)
    }

    @Test
    fun userWordUpdateSafely_returnsDuplicateOnlyForDifferentItemWithSameKey() = runTest {
        val dao = FakeUserWordDao(
            mutableListOf(
                UserWord(id = 1, word = "x", reading = "y", posIndex = 0, posScore = 4000),
                UserWord(id = 2, word = "a", reading = "b", posIndex = 0, posScore = 4000)
            )
        )
        val viewModel = UserDictionaryViewModel(
            UserDictionaryRepository(dao),
            fakeApplication()
        )

        val duplicateResult = viewModel.updateSafely(
            UserWord(id = 2, word = "x", reading = "y", posIndex = 0, posScore = 4000)
        )
        val sameItemResult = viewModel.updateSafely(
            UserWord(id = 1, word = "x", reading = "y", posIndex = 0, posScore = 4000)
        )

        assertEquals(UserWordUpdateResult.Duplicate, duplicateResult)
        assertEquals(UserWordUpdateResult.Updated, sameItemResult)
    }

    private fun fakeApplication(): Application {
        val application = mock<Application>()
        val resources = mock<Resources>()
        whenever(resources.getStringArray(net.pakutoma.jasmine.core.R.array.parts_of_speech))
            .thenReturn(arrayOf("名詞"))
        whenever(application.resources).thenReturn(resources)
        return application
    }
}

private class FakeLearnDao(
    private val entries: MutableList<LearnEntity>
) : LearnDao {
    override suspend fun insert(learnData: LearnEntity) {
        if (entries.none { it.input == learnData.input && it.out == learnData.out }) {
            entries.add(learnData)
        }
    }

    override suspend fun findByInput(input: String): List<LearnResult>? = entries
        .filter { it.input == input }
        .map { LearnResult(it.out, it.score.toInt()) }

    override suspend fun findByInputAndOutput(input: String, output: String): LearnEntity? =
        entries.firstOrNull { it.input == input && it.out == output }

    override suspend fun existsDuplicateForUpdate(
        input: String,
        output: String,
        excludeId: Int
    ): Boolean = entries.any { it.input == input && it.out == output && it.id != excludeId }

    override fun all(): Flow<List<LearnEntity>> = flowOf(entries)

    override suspend fun getAllSuspend(): List<LearnEntity> = entries

    override suspend fun insertAll(learnDataList: List<LearnEntity>) {
        learnDataList.forEach { insert(it) }
    }

    override suspend fun predictiveSearchByInput(
        prefix: String,
        prefixUpperBound: String,
        limit: Int,
    ): List<LearnEntity> =
        entries.filter { it.input.startsWith(prefix) }.take(limit)

    override suspend fun findCommonPrefixes(searchTerm: String): List<LearnEntity> =
        entries.filter { searchTerm.startsWith(it.input) }

    override suspend fun findByInputPrefix(
        prefix: String,
        prefixUpperBound: String,
    ): List<LearnEntity> =
        entries.filter { it.input.startsWith(prefix) }.sortedByDescending { it.input.length }

    override suspend fun updateLearnedData(learnData: LearnEntity) {
        val id = learnData.id ?: return
        if (existsDuplicateForUpdate(learnData.input, learnData.out, id)) {
            throw SQLiteConstraintException()
        }
        val index = entries.indexOfFirst { it.id == id }
        if (index >= 0) entries[index] = learnData
    }

    override suspend fun touchLastUsedAt(input: String, output: String, lastUsedAt: Long): Int {
        val index = entries.indexOfFirst { it.input == input && it.out == output }
        if (index < 0) return 0
        val existing = entries[index]
        if (existing.lastUsedAt < lastUsedAt) {
            entries[index] = existing.copy(lastUsedAt = lastUsedAt)
        }
        return 1
    }

    override suspend fun count(): Int = entries.size

    override suspend fun countByKnown(isKnownWord: Boolean): Int =
        entries.count { it.isKnownWord == isKnownWord }

    override suspend fun getLruOrderedKnownKeys(): List<LearnEntryKey> = entries
        .filter { it.isKnownWord }
        .sortedWith(
            compareByDescending<LearnEntity> { it.lastUsedAt }
                .thenByDescending { it.id ?: Int.MIN_VALUE }
        )
        .map { LearnEntryKey(it.input, it.out) }

    override suspend fun deleteLeastRecentlyUsedByKnown(
        isKnownWord: Boolean,
        deleteCount: Int,
    ): Int {
        if (deleteCount <= 0) return 0
        val toDelete = entries
            .filter { it.isKnownWord == isKnownWord }
            .sortedWith(compareBy<LearnEntity> { it.lastUsedAt }.thenBy { it.id ?: Int.MAX_VALUE })
            .take(deleteCount)
            .toSet()
        val before = entries.size
        entries.removeAll(toDelete)
        return before - entries.size
    }

    override suspend fun delete(learnData: LearnEntity) {
        entries.removeAll { it.id == learnData.id }
    }

    override suspend fun deleteAll() {
        entries.clear()
    }

    override suspend fun deleteByInput(input: String): Int {
        val before = entries.size
        entries.removeAll { it.input == input }
        return before - entries.size
    }

    override suspend fun deleteByInputAndOutput(input: String, output: String): Int {
        val before = entries.size
        entries.removeAll { it.input == input && it.out == output }
        return before - entries.size
    }
}

private class FakeUserWordDao(
    private val words: MutableList<UserWord>
) : UserWordDao {
    override fun getAll(): LiveData<List<UserWord>> = MutableLiveData(words)

    override suspend fun getAllSuspend(): List<UserWord> = words

    override fun searchByReadingPrefix(prefix: String): LiveData<List<UserWord>> =
        MutableLiveData(words.filter { it.reading.startsWith(prefix) })

    override suspend fun searchByReadingPrefixSuspend(
        prefix: String,
        limit: Int
    ): List<UserWord> = words.filter { it.reading.startsWith(prefix) }.take(limit)

    override suspend fun searchByReadingExactSuspend(reading: String): List<UserWord> =
        words.filter { it.reading == reading }

    override suspend fun existsDuplicateForUpdate(
        word: String,
        reading: String,
        excludeId: Int
    ): Boolean = words.any { it.word == word && it.reading == reading && it.id != excludeId }

    override suspend fun commonPrefixSearchInUserDict(inputStr: String): List<UserWord> =
        words.filter { inputStr.startsWith(it.reading) }

    override suspend fun insert(userWord: UserWord) {
        if (words.none { it.word == userWord.word && it.reading == userWord.reading }) {
            words.add(userWord)
        }
    }

    override suspend fun insertAll(words: List<UserWord>): List<Long> {
        return words.map { userWord ->
            if (this.words.none { it.word == userWord.word && it.reading == userWord.reading }) {
                this.words.add(userWord)
                this.words.size.toLong()
            } else {
                -1L
            }
        }
    }

    override suspend fun update(userWord: UserWord) {
        if (existsDuplicateForUpdate(userWord.word, userWord.reading, userWord.id)) {
            throw SQLiteConstraintException()
        }
        val index = words.indexOfFirst { it.id == userWord.id }
        if (index >= 0) words[index] = userWord
    }

    override suspend fun delete(id: Int) {
        words.removeAll { it.id == id }
    }

    override suspend fun deleteAll() {
        words.clear()
    }
}
