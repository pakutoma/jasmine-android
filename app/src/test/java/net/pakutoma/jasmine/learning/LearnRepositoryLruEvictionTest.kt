package net.pakutoma.jasmine.learning

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import net.pakutoma.jasmine.database.AppDatabase
import net.pakutoma.jasmine.learning.database.LearnDao
import net.pakutoma.jasmine.learning.database.LearnEntity
import net.pakutoma.jasmine.repository.LearnRepository
import net.pakutoma.jasmine.repository.LearnUpdateResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LearnRepositoryLruEvictionTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: LearnRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = LearnRepository(database.learnDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun defaultPoolCapacitiesMatchSpecification() {
        assertEquals(500, LearnDao.DEFAULT_MAX_KNOWN_LEARN_ENTRIES)
        assertEquals(5_000, LearnDao.DEFAULT_MAX_UNKNOWN_LEARN_ENTRIES)
    }

    @Test
    fun evictsKnownAndUnknownPoolsIndependently() = runBlocking {
        repository.upsertLearnedDataBatch(
            learnDataList = listOf(
                LearnEntity(input = "あさ", out = "朝", lastUsedAt = 100L, isKnownWord = true),
                LearnEntity(input = "ひる", out = "昼", lastUsedAt = 200L, isKnownWord = true),
                LearnEntity(input = "みちいち", out = "未知一", lastUsedAt = 10L, isKnownWord = false),
                LearnEntity(input = "みちに", out = "未知二", lastUsedAt = 20L, isKnownWord = false),
                LearnEntity(input = "みちさん", out = "未知三", lastUsedAt = 30L, isKnownWord = false),
            ),
            allowJapaneseWithSymbolsAndNumbers = true,
            maxKnownEntries = 2,
            maxUnknownEntries = 3,
        )
        assertEquals(5, repository.allSuspend().size)

        // 既知語を 1 件追加 → 既知語プール最古の "あさ" のみ evict され、未知語（lastUsedAt=10..30）は残る
        repository.upsertLearnedDataBatch(
            learnDataList = listOf(
                LearnEntity(input = "よる", out = "夜", lastUsedAt = 300L, isKnownWord = true),
            ),
            allowJapaneseWithSymbolsAndNumbers = true,
            maxKnownEntries = 2,
            maxUnknownEntries = 3,
        )

        val afterKnownOverflow = repository.allSuspend().map { it.input to it.out }.toSet()
        assertEquals(5, afterKnownOverflow.size)
        assertFalse(("あさ" to "朝") in afterKnownOverflow)
        assertTrue(("ひる" to "昼") in afterKnownOverflow)
        assertTrue(("よる" to "夜") in afterKnownOverflow)
        assertTrue(("みちいち" to "未知一") in afterKnownOverflow)
        assertTrue(("みちに" to "未知二") in afterKnownOverflow)
        assertTrue(("みちさん" to "未知三") in afterKnownOverflow)

        // 未知語を 1 件追加 → 未知語プール最古の "みちいち" のみ evict され、既知語はすべて残る
        repository.upsertLearnedDataBatch(
            learnDataList = listOf(
                LearnEntity(input = "みちよん", out = "未知四", lastUsedAt = 40L, isKnownWord = false),
            ),
            allowJapaneseWithSymbolsAndNumbers = true,
            maxKnownEntries = 2,
            maxUnknownEntries = 3,
        )

        val afterUnknownOverflow = repository.allSuspend().map { it.input to it.out }.toSet()
        assertEquals(5, afterUnknownOverflow.size)
        assertTrue(("ひる" to "昼") in afterUnknownOverflow)
        assertTrue(("よる" to "夜") in afterUnknownOverflow)
        assertFalse(("みちいち" to "未知一") in afterUnknownOverflow)
        assertTrue(("みちに" to "未知二") in afterUnknownOverflow)
        assertTrue(("みちさん" to "未知三") in afterUnknownOverflow)
        assertTrue(("みちよん" to "未知四") in afterUnknownOverflow)
    }

    @Test
    fun evictsOldestIdFirstWhenLastUsedAtTiesWithinPool() = runBlocking {
        repository.upsertLearnedDataBatch(
            learnDataList = listOf(
                LearnEntity(input = "いち", out = "一", lastUsedAt = 100L, isKnownWord = true),
                LearnEntity(input = "に", out = "二", lastUsedAt = 100L, isKnownWord = true),
                LearnEntity(input = "さん", out = "三", lastUsedAt = 100L, isKnownWord = true),
            ),
            allowJapaneseWithSymbolsAndNumbers = true,
            maxKnownEntries = 2,
            maxUnknownEntries = 5,
        )

        val remaining = repository.allSuspend().map { it.input }.toSet()
        assertEquals(setOf("に", "さん"), remaining)
    }

    @Test
    fun unknownWordUpsertAndTouchDoNotShiftKnownWordLruRanks() = runBlocking {
        repository.upsertLearnedDataBatch(
            learnDataList = listOf(
                LearnEntity(input = "あさ", out = "朝", lastUsedAt = 100L, isKnownWord = true),
                LearnEntity(input = "ひる", out = "昼", lastUsedAt = 200L, isKnownWord = true),
                LearnEntity(input = "よる", out = "夜", lastUsedAt = 300L, isKnownWord = true),
                LearnEntity(input = "しうんすみか", out = "紫雲清夏", lastUsedAt = 50L, isKnownWord = false),
                LearnEntity(input = "みちご", out = "未知語", lastUsedAt = 60L, isKnownWord = false),
            ),
            allowJapaneseWithSymbolsAndNumbers = true,
            maxKnownEntries = 5,
            maxUnknownEntries = 2,
        )

        // 既知語の初期順位を確認（0 = よる, 1 = ひる, 2 = あさ）、未知語は lruRank = null
        assertEquals(0, repository.findExactMatchesForConversionWithLruRank("よる").single().lruRank)
        assertEquals(1, repository.findExactMatchesForConversionWithLruRank("ひる").single().lruRank)
        assertEquals(2, repository.findExactMatchesForConversionWithLruRank("あさ").single().lruRank)
        assertNull(repository.findExactMatchesForConversionWithLruRank("しうんすみか").single().lruRank)

        // 未知語を touch（1 位確定相当）しても、既知語の lruRank は全くずれない
        val revisionBeforeTouch = repository.conversionRevision
        val touched = repository.touchExistingEntries(
            keys = listOf("しうんすみか" to "紫雲清夏"),
            lastUsedAt = 900L,
        )
        assertEquals(1, touched)
        assertEquals(revisionBeforeTouch, repository.conversionRevision)
        assertEquals(0, repository.findExactMatchesForConversionWithLruRank("よる").single().lruRank)
        assertEquals(1, repository.findExactMatchesForConversionWithLruRank("ひる").single().lruRank)
        assertEquals(2, repository.findExactMatchesForConversionWithLruRank("あさ").single().lruRank)
        val touchedUnknown = repository.findExactMatchesForConversionWithLruRank("しうんすみか").single()
        assertNull(touchedUnknown.lruRank)
        assertEquals(900L, touchedUnknown.entity.lastUsedAt)

        // 新規未知語を追加しても既知語の lruRank は 0, 1, 2 のまま維持され、
        // 未知語プール側では touch された "しうんすみか" が生き残り "みちご" が evict される
        repository.upsertLearnedDataBatch(
            learnDataList = listOf(
                LearnEntity(input = "しんみち", out = "新未知", lastUsedAt = 1000L, isKnownWord = false),
            ),
            allowJapaneseWithSymbolsAndNumbers = true,
            maxKnownEntries = 5,
            maxUnknownEntries = 2,
        )
        assertEquals(0, repository.findExactMatchesForConversionWithLruRank("よる").single().lruRank)
        assertEquals(1, repository.findExactMatchesForConversionWithLruRank("ひる").single().lruRank)
        assertEquals(2, repository.findExactMatchesForConversionWithLruRank("あさ").single().lruRank)
        assertNull(repository.findExactMatchesForConversionWithLruRank("しんみち").single().lruRank)

        val unknownRemaining = repository.allSuspend().filter { !it.isKnownWord }.map { it.input }.toSet()
        assertEquals(setOf("しうんすみか", "しんみち"), unknownRemaining)
    }

    @Test
    fun touchExistingKnownEntryRefreshesRankWithoutInvalidatingSnapshot() = runBlocking {
        repository.upsertLearnedDataBatch(
            learnDataList = listOf(
                LearnEntity(input = "あさ", out = "朝", lastUsedAt = 100L, isKnownWord = true),
                LearnEntity(input = "ひる", out = "昼", lastUsedAt = 200L, isKnownWord = true),
                LearnEntity(input = "よる", out = "夜", lastUsedAt = 300L, isKnownWord = true),
            ),
            allowJapaneseWithSymbolsAndNumbers = true,
            maxKnownEntries = 3,
            maxUnknownEntries = 10,
        )

        val beforeTouch = repository.findExactMatchesForConversionWithLruRank("あさ").single()
        assertEquals(100L, beforeTouch.entity.lastUsedAt)
        assertEquals(2, beforeTouch.lruRank)
        val revisionBefore = repository.conversionRevision

        val updated = repository.touchExistingEntries(
            keys = listOf("あさ" to "朝", "ない" to "無い"),
            lastUsedAt = 500L,
        )

        assertEquals(1, updated)
        assertEquals(revisionBefore, repository.conversionRevision)
        assertEquals(0, repository.findExactMatchesForConversionWithLruRank("あさ").single().lruRank)
        assertEquals(1, repository.findExactMatchesForConversionWithLruRank("よる").single().lruRank)
        assertEquals(2, repository.findExactMatchesForConversionWithLruRank("ひる").single().lruRank)

        // 新規既知語を追加すると touch 済みの "あさ" は残り、最古の "ひる" が evict される
        repository.upsertLearnedDataBatch(
            learnDataList = listOf(
                LearnEntity(input = "ばん", out = "晩", lastUsedAt = 600L, isKnownWord = true),
            ),
            allowJapaneseWithSymbolsAndNumbers = true,
            maxKnownEntries = 3,
            maxUnknownEntries = 10,
        )
        val remaining = repository.allSuspend().map { it.input to it.out }.toSet()
        assertTrue(("あさ" to "朝") in remaining)
        assertFalse(("ひる" to "昼") in remaining)
    }

    @Test
    fun updateSafelyReclassifyingUnknownToKnownEnforcesKnownPoolCapacity() = runBlocking {
        repository.upsertLearnedDataBatch(
            learnDataList = listOf(
                LearnEntity(input = "あさ", out = "朝", lastUsedAt = 100L, isKnownWord = true),
                LearnEntity(input = "ひる", out = "昼", lastUsedAt = 200L, isKnownWord = true),
                LearnEntity(input = "みち", out = "未知", lastUsedAt = 300L, isKnownWord = false),
            ),
            allowJapaneseWithSymbolsAndNumbers = true,
            maxKnownEntries = 2,
            maxUnknownEntries = 5,
        )

        val unknownEntry = repository.findLearnDataByInputAndOutput("みち", "未知")!!
        val result = repository.updateSafely(
            learnData = unknownEntry.copy(input = "よる", out = "夜", isKnownWord = true),
            maxKnownEntries = 2,
            maxUnknownEntries = 5,
        )

        assertEquals(LearnUpdateResult.Updated, result)
        val knownInputs = repository.allSuspend().filter { it.isKnownWord }.map { it.input }.toSet()
        assertEquals(setOf("ひる", "よる"), knownInputs)
    }

    @Test
    fun upsertBatchPersistsKnownIdentityHiraganaWithPosAndMergesMultiplePosPairs() = runBlocking {
        repository.upsertLearnedDataBatch(
            learnDataList = listOf(
                LearnEntity(
                    input = "い",
                    out = "い",
                    leftId = 10,
                    rightId = 10,
                    lastUsedAt = 100L,
                    isKnownWord = true,
                ),
                LearnEntity(
                    input = "ありがとう",
                    out = "ありがとう",
                    leftId = null,
                    rightId = null,
                    lastUsedAt = 150L,
                    isKnownWord = true,
                ),
                LearnEntity(
                    input = "きょうはありがとう",
                    out = "きょうはありがとう",
                    leftId = 10,
                    rightId = 10,
                    lastUsedAt = 200L,
                    isKnownWord = false,
                ),
            ),
            allowJapaneseWithSymbolsAndNumbers = true,
        )

        val first = repository.allSuspend()
        assertEquals(listOf("い" to "い"), first.map { it.input to it.out })
        assertEquals("10:10", first.single().posPairs)

        // 別品詞の同じひらがな語（例: 「居ます」の動詞語幹）を学習すると既存品詞を上書きせず追記マージする
        repository.upsertLearnedDataBatch(
            learnDataList = listOf(
                LearnEntity(
                    input = "い",
                    out = "い",
                    leftId = 20,
                    rightId = 20,
                    lastUsedAt = 300L,
                    isKnownWord = true,
                ),
            ),
            allowJapaneseWithSymbolsAndNumbers = true,
        )

        val merged = repository.findLearnDataByInputAndOutput("い", "い")!!
        assertEquals("10:10,20:20", merged.posPairs)
        assertEquals(20.toShort(), merged.leftId)
        assertEquals(20.toShort(), merged.rightId)
    }
}
