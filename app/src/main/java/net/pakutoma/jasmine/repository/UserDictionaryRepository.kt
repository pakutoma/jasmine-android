package net.pakutoma.jasmine.repository

import androidx.lifecycle.LiveData
import net.pakutoma.jasmine.user_dictionary.PosMapper
import net.pakutoma.jasmine.user_dictionary.database.UserWord
import net.pakutoma.jasmine.user_dictionary.database.UserWordDao
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ユーザー辞書データへのアクセスを抽象化するリポジトリ。
 * ViewModelはDAOを直接操作する代わりにこのリポジトリを使用します。
 *
 * @param userWordDao Hiltによって注入されるデータアクセスオブジェクト。
 */
@Singleton
class UserDictionaryRepository @Inject constructor(
    private val userWordDao: UserWordDao
) {
    @Volatile
    private var conversionSnapshot: Map<Char, List<UserWord>>? = null
    @Volatile
    var conversionRevision: Long = 0
        private set
    private val conversionSnapshotMutex = Mutex()

    val allWords: LiveData<List<UserWord>> = userWordDao.getAll()

    fun searchByReadingPrefix(prefix: String): LiveData<List<UserWord>> {
        return userWordDao.searchByReadingPrefix(prefix)
    }

    suspend fun searchByReadingPrefixSuspend(prefix: String, limit: Int): List<UserWord> {
        return userWordDao.searchByReadingPrefixSuspend(prefix, limit)
    }

    suspend fun searchByReadingExactMatchSuspend(prefix: String): List<UserWord> {
        return userWordDao.searchByReadingExactSuspend(prefix)
    }

    suspend fun existsDuplicateForUpdate(word: String, reading: String, excludeId: Int): Boolean {
        return userWordDao.existsDuplicateForUpdate(word, reading, excludeId)
    }

    suspend fun commonPrefixSearchInUserDict(prefix: String): List<UserWord> {
        val firstCharacter = prefix.firstOrNull() ?: return emptyList()
        return getConversionSnapshot()[firstCharacter]
            ?.asSequence()
            ?.filter { prefix.startsWith(it.reading) }
            ?.toList()
            .orEmpty()
    }

    /**
     * Incremental lattice append only needs entries whose reading ends at the new input tail.
     * Earlier, shorter common-prefix matches are already present in the committed graph.
     */
    suspend fun exactMatchesForConversion(reading: String): List<UserWord> {
        val firstCharacter = reading.firstOrNull() ?: return emptyList()
        return getConversionSnapshot()[firstCharacter]
            ?.asSequence()
            ?.filter { it.reading == reading }
            ?.toList()
            .orEmpty()
    }

    suspend fun allWordsSuspend(): List<UserWord> {
        return userWordDao.getAllSuspend()
    }

    suspend fun insert(userWord: UserWord) {
        userWordDao.insert(userWord)
        invalidateConversionSnapshot()
    }

    suspend fun insertAll(words: List<UserWord>): Int {
        if (words.isEmpty()) return 0
        val insertedCount = userWordDao.insertAll(words).count { it != -1L }
        if (insertedCount > 0) {
            invalidateConversionSnapshot()
        }
        return insertedCount
    }

    suspend fun update(userWord: UserWord) {
        userWordDao.update(userWord)
        invalidateConversionSnapshot()
    }

    suspend fun delete(id: Int) {
        userWordDao.delete(id)
        invalidateConversionSnapshot()
    }

    suspend fun deleteAll() {
        userWordDao.deleteAll()
        invalidateConversionSnapshot()
    }

    private suspend fun getConversionSnapshot(): Map<Char, List<UserWord>> {
        conversionSnapshot?.let { return it }
        return conversionSnapshotMutex.withLock {
            conversionSnapshot ?: userWordDao.getAllSuspend()
                .asSequence()
                .filter { it.reading.isNotEmpty() && PosMapper.isLatticeEligible(it.posIndex) }
                .groupBy { it.reading.first() }
                .mapValues { (_, words) -> words.sortedByDescending { it.reading.length } }
                .also { conversionSnapshot = it }
        }
    }

    private fun invalidateConversionSnapshot() {
        conversionSnapshot = null
        conversionRevision++
    }

}
