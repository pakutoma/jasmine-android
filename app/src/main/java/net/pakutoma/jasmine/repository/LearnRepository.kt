package net.pakutoma.jasmine.repository

import android.database.sqlite.SQLiteConstraintException
import net.pakutoma.jasmine.learning.LearningEligibilityPolicy
import net.pakutoma.jasmine.learning.LruRankIndex
import net.pakutoma.jasmine.learning.database.LearnDao
import net.pakutoma.jasmine.learning.database.LearnEntity
import net.pakutoma.jasmine.learning.database.LearnedPosPairs
import net.pakutoma.jasmine.learning.model.LearnResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * ラティス変換時に参照する学習エントリと、既知語プール内での LRU 順位（0 = 最新）。
 * 未知語（`entity.isKnownWord == false`）は順位減衰を行わないため `lruRank = null` とする。
 */
data class ConversionLearnedWord(
    val entity: LearnEntity,
    val lruRank: Int?,
)

@Singleton
class LearnRepository @Inject constructor(
    private val learnDao: LearnDao
) {
    @Volatile
    private var conversionSnapshot: Map<Char, List<LearnEntity>> = emptyMap()
    @Volatile
    private var lruRankIndex: LruRankIndex? = null
    @Volatile
    var conversionRevision: Long = 0
        private set
    private val conversionSnapshotMutex = Mutex()
    private val lruIndexLock = Any()

    suspend fun insertLearnedData(learnData: LearnEntity) {
        learnDao.insert(learnData)
        invalidateConversionSnapshot()
    }

    suspend fun insertAll(learnDataList: List<LearnEntity>) {
        learnDao.insertAll(learnDataList)
        invalidateConversionSnapshot()
    }

    suspend fun findLearnDataByInput(input: String): List<LearnResult>? =
        learnDao.findByInput(input)?.sortedBy { it.score }

    suspend fun findLearnDataByInputAndOutput(input: String, output: String): LearnEntity? =
        learnDao.findByInputAndOutput(input, output)

    suspend fun existsDuplicateForUpdate(input: String, output: String, excludeId: Int): Boolean =
        learnDao.existsDuplicateForUpdate(input, output, excludeId)

    suspend fun upsertLearnedData(
        learnData: LearnEntity,
        allowJapaneseWithSymbolsAndNumbers: Boolean = true,
    ) = upsertLearnedDataBatch(
        learnDataList = listOf(learnData),
        allowJapaneseWithSymbolsAndNumbers = allowJapaneseWithSymbolsAndNumbers,
    )

    suspend fun upsertLearnedDataBatch(
        learnDataList: List<LearnEntity>,
        allowJapaneseWithSymbolsAndNumbers: Boolean,
        maxKnownEntries: Int = LearnDao.DEFAULT_MAX_KNOWN_LEARN_ENTRIES,
        maxUnknownEntries: Int = LearnDao.DEFAULT_MAX_UNKNOWN_LEARN_ENTRIES,
    ) {
        val eligibleEntries = learnDataList.filter { entry ->
            LearningEligibilityPolicy.isEligible(
                input = entry.input,
                output = entry.out,
                allowJapaneseWithSymbolsAndNumbers = allowJapaneseWithSymbolsAndNumbers,
                isKnownWord = entry.isKnownWord,
                hasPosIds = LearnedPosPairs.hasAny(
                    posPairs = entry.posPairs,
                    fallbackLeftId = entry.leftId,
                    fallbackRightId = entry.rightId,
                ),
            )
        }
        if (eligibleEntries.isEmpty()) return
        learnDao.upsertLearningEntries(
            learnDataList = eligibleEntries,
            maxKnownEntries = maxKnownEntries,
            maxUnknownEntries = maxUnknownEntries,
        )
        invalidateConversionSnapshot()
    }

    /**
     * 既に学習済みのエントリに対してのみ `lastUsedAt`（LRU 鮮度）を更新する。
     * 新規追加やスコア変更を伴わないため、変換用スナップショットの DB 再構築は行わず、
     * 読み込み済みバケットの `lastUsedAt` と既知語専用の Fenwick Tree LRU 順位インデックスを O(log M) で同期する。
     * 未知語の touch は DB の `lastUsedAt`（LRU 寿命）のみ延ばし、既知語の `lruRank` には影響しない。
     */
    suspend fun touchExistingEntries(
        keys: List<Pair<String, String>>,
        lastUsedAt: Long,
    ): Int {
        if (keys.isEmpty()) return 0
        val distinctKeys = keys.asSequence()
            .filter { (input, output) -> input.isNotBlank() && output.isNotBlank() }
            .distinct()
            .toList()
        if (distinctKeys.isEmpty()) return 0
        val updatedCount = learnDao.touchExistingEntries(distinctKeys, lastUsedAt)
        if (updatedCount > 0 && (conversionSnapshot.isNotEmpty() || lruRankIndex != null)) {
            updateCachedRecency(distinctKeys, lastUsedAt)
        }
        return updatedCount
    }

    /**
     * Calls the DAO to perform a predictive search for entries starting with the given prefix.
     *
     * @param prefix The prefix to search for.
     * @param limit The maximum number of results.
     * @return A list of matching LearnEntity objects.
     */
    suspend fun predictiveSearchByInput(prefix: String, limit: Int): List<LearnEntity> =
        learnDao.predictiveSearchByInput(prefix, prefix.upperBound(), limit)

    /**
     * Calls the DAO to find entries that are a common prefix of the given search term.
     *
     * @param searchTerm The term to search with.
     * @return A list of matching LearnEntity objects.
     */
    suspend fun findCommonPrefixes(searchTerm: String): List<LearnEntity> {
        val firstCharacter = searchTerm.firstOrNull() ?: return emptyList()
        return getConversionBucket(firstCharacter)
            .asSequence()
            .filter { searchTerm.startsWith(it.input) }
            .toList()
    }

    suspend fun findExactMatchesForConversion(input: String): List<LearnEntity> {
        val firstCharacter = input.firstOrNull() ?: return emptyList()
        return getConversionBucket(firstCharacter)
            .asSequence()
            .filter { it.input == input }
            .toList()
    }

    suspend fun findCommonPrefixesWithLruRank(searchTerm: String): List<ConversionLearnedWord> =
        attachLruRanks(findCommonPrefixes(searchTerm))

    suspend fun findExactMatchesForConversionWithLruRank(input: String): List<ConversionLearnedWord> =
        attachLruRanks(findExactMatchesForConversion(input))

    private suspend fun attachLruRanks(matches: List<LearnEntity>): List<ConversionLearnedWord> {
        if (matches.isEmpty()) return emptyList()
        if (matches.none { it.isKnownWord }) {
            return matches.map { ConversionLearnedWord(entity = it, lruRank = null) }
        }
        val index = getLruRankIndex()
        return synchronized(lruIndexLock) {
            matches.map { entity ->
                val rank = if (entity.isKnownWord) {
                    index.rankOf(entity.input to entity.out) ?: 0
                } else {
                    null
                }
                ConversionLearnedWord(entity = entity, lruRank = rank)
            }
        }
    }

    fun all(): Flow<List<LearnEntity>> = learnDao.all()

    suspend fun allSuspend(): List<LearnEntity> = learnDao.getAllSuspend()

    suspend fun delete(learnData: LearnEntity) {
        learnDao.delete(learnData)
        invalidateConversionSnapshot()
    }

    suspend fun deleteAll() {
        learnDao.deleteAll()
        invalidateConversionSnapshot()
    }

    suspend fun deleteByInput(input: String): Int {
        return learnDao.deleteByInput(input).also { invalidateConversionSnapshot() }
    }

    suspend fun deleteByInputAndOutput(input: String, output: String): Int {
        return learnDao.deleteByInputAndOutput(input, output)
            .also { invalidateConversionSnapshot() }
    }

    suspend fun update(
        learnData: LearnEntity,
        maxKnownEntries: Int = LearnDao.DEFAULT_MAX_KNOWN_LEARN_ENTRIES,
        maxUnknownEntries: Int = LearnDao.DEFAULT_MAX_UNKNOWN_LEARN_ENTRIES,
    ) {
        learnDao.updateLearnedDataAndEvict(
            learnData = learnData,
            maxKnownEntries = maxKnownEntries,
            maxUnknownEntries = maxUnknownEntries,
        )
        invalidateConversionSnapshot()
    }

    suspend fun updateSafely(
        learnData: LearnEntity,
        maxKnownEntries: Int = LearnDao.DEFAULT_MAX_KNOWN_LEARN_ENTRIES,
        maxUnknownEntries: Int = LearnDao.DEFAULT_MAX_UNKNOWN_LEARN_ENTRIES,
    ): LearnUpdateResult {
        return try {
            val id = learnData.id ?: return LearnUpdateResult.Error
            if (existsDuplicateForUpdate(learnData.input, learnData.out, id)) {
                return LearnUpdateResult.Duplicate
            }
            update(
                learnData = learnData,
                maxKnownEntries = maxKnownEntries,
                maxUnknownEntries = maxUnknownEntries,
            )
            LearnUpdateResult.Updated
        } catch (e: CancellationException) {
            throw e
        } catch (_: SQLiteConstraintException) {
            LearnUpdateResult.Duplicate
        } catch (_: Exception) {
            LearnUpdateResult.Error
        }
    }

    private suspend fun getConversionBucket(firstCharacter: Char): List<LearnEntity> {
        conversionSnapshot[firstCharacter]?.let { return it }
        return conversionSnapshotMutex.withLock {
            conversionSnapshot[firstCharacter] ?: learnDao.findByInputPrefix(
                firstCharacter.toString(),
                firstCharacter.toString().upperBound(),
            ).also { words ->
                conversionSnapshot = conversionSnapshot + (firstCharacter to words)
            }
        }
    }

    private suspend fun getLruRankIndex(): LruRankIndex {
        lruRankIndex?.let { return it }
        return conversionSnapshotMutex.withLock {
            lruRankIndex ?: LruRankIndex.fromNewestFirst(
                learnDao.getLruOrderedKnownKeys().map { it.input to it.out }
            ).also { lruRankIndex = it }
        }
    }

    private fun invalidateConversionSnapshot() {
        conversionSnapshot = emptyMap()
        lruRankIndex = null
        conversionRevision++
    }

    private suspend fun updateCachedRecency(
        keys: List<Pair<String, String>>,
        lastUsedAt: Long,
    ) {
        val keysByFirstChar = keys.groupBy { (input, _) -> input.first() }
        conversionSnapshotMutex.withLock {
            val current = conversionSnapshot
            if (current.isNotEmpty()) {
                var updatedMap: MutableMap<Char, List<LearnEntity>>? = null
                for ((firstChar, charKeys) in keysByFirstChar) {
                    val bucket = current[firstChar] ?: continue
                    val keySet = charKeys.toHashSet()
                    var bucketChanged = false
                    val nextBucket = bucket.map { entity ->
                        if ((entity.input to entity.out) in keySet && entity.lastUsedAt < lastUsedAt) {
                            bucketChanged = true
                            entity.copy(lastUsedAt = lastUsedAt)
                        } else {
                            entity
                        }
                    }
                    if (bucketChanged) {
                        val map = updatedMap ?: current.toMutableMap().also { updatedMap = it }
                        map[firstChar] = nextBucket
                    }
                }
                if (updatedMap != null) {
                    conversionSnapshot = updatedMap!!
                }
            }

            lruRankIndex?.let { index ->
                synchronized(lruIndexLock) {
                    index.touchAll(keys)
                }
            }
        }
    }
}

private fun String.upperBound(): String = this + '\uFFFF'

enum class LearnUpdateResult {
    Updated,
    Duplicate,
    Error,
}
