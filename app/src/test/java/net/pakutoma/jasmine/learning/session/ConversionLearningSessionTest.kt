package net.pakutoma.jasmine.learning.session

import net.pakutoma.jasmine.converter.candidate.CandidateConversionSegment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversionLearningSessionTest {

    @Test
    fun fullSentenceSecondChoiceLearnsOnlyDiffWordsAndNotWholeSentence() {
        val topSegments = listOf(
            seg("きょう", "今日", 0, 3, leftId = 10, rightId = 10, cost = 3500),
            seg("は", "は", 3, 1, leftId = 20, rightId = 20, cost = 1000),
            seg("きしゃ", "記者", 4, 3, leftId = 30, rightId = 30, cost = 4200),
            seg("に", "に", 7, 1, leftId = 40, rightId = 40, cost = 1000),
            seg("いく", "行く", 8, 2, leftId = 50, rightId = 50, cost = 3200),
        )
        val selectedSegments = listOf(
            seg("きょう", "今日", 0, 3, leftId = 10, rightId = 10, cost = 3500),
            seg("は", "は", 3, 1, leftId = 20, rightId = 20, cost = 1000),
            seg("きしゃ", "貴社", 4, 3, leftId = 31, rightId = 31, cost = 4800),
            seg("に", "に", 7, 1, leftId = 40, rightId = 40, cost = 1000),
            seg("いく", "行く", 8, 2, leftId = 50, rightId = 50, cost = 3200),
        )

        val session = ConversionLearningSession()
        session.beginIfNeeded(
            reading = "きょうはきしゃにいく",
            initialTopSurface = "今日は記者に行く",
            initialTopSegments = topSegments,
        )
        session.record(
            LearningFragment(
                reading = "きょうはきしゃにいく",
                output = "今日は貴社に行く",
                candidateScore = 1,
                candidateIndex = 1,
                leftId = 10,
                rightId = 50,
                conversionSegments = selectedSegments,
                topCandidateSurface = "今日は記者に行く",
                topCandidateSegments = topSegments,
            )
        )

        val result = session.finish(learnFirstCandidate = false, timestamp = 500L)

        assertEquals(1, result.upsertEntries.size)
        val learned = result.upsertEntries.single()
        assertEquals("きしゃ", learned.input)
        assertEquals("貴社", learned.out)
        assertEquals(31.toShort(), learned.leftId)
        assertEquals(31.toShort(), learned.rightId)
        assertEquals(4300, learned.score)
        assertFalse(learned.isPhrase)

        assertTrue(("きょう" to "今日") in result.touchKeys)
        assertTrue(("いく" to "行く") in result.touchKeys)
        assertFalse(("きしゃ" to "貴社") in result.touchKeys)
    }

    @Test
    fun clauseReboundaryInSingleSentenceSkipsHiraganaParticlesAndLearnsContentWordOnly() {
        val topSegments = listOf(
            seg("ここ", "ここ", 0, 2),
            seg("で", "で", 2, 1),
            seg("はきもの", "履物", 3, 4),
            seg("を", "を", 7, 1),
            seg("ぬぐ", "脱ぐ", 8, 2),
        )
        val selectedSegments = listOf(
            seg("ここ", "ここ", 0, 2),
            seg("では", "では", 2, 2),
            seg("きもの", "着物", 4, 3),
            seg("を", "を", 7, 1),
            seg("ぬぐ", "脱ぐ", 8, 2),
        )

        val session = ConversionLearningSession()
        session.beginIfNeeded(
            reading = "ここではきものをぬぐ",
            initialTopSurface = "ここで履物を脱ぐ",
            initialTopSegments = topSegments,
        )
        session.record(
            LearningFragment(
                reading = "ここではきものをぬぐ",
                output = "ここでは着物を脱ぐ",
                candidateScore = 1,
                candidateIndex = 1,
                conversionSegments = selectedSegments,
                topCandidateSurface = "ここで履物を脱ぐ",
                topCandidateSegments = topSegments,
            )
        )

        val result = session.finish(learnFirstCandidate = false, timestamp = 550L)

        // `では -> では`（ひらがなそのまま）は学習せず、`きもの -> 着物` のみ学習する
        assertEquals(listOf("きもの" to "着物"), result.upsertEntries.map { it.input to it.out })
    }

    @Test
    fun separatedCommitInLongSentenceLearnsOnlyMinimalMismatchSpan() {
        // 初期 1 位: 今日は / 紫雲 / 栖 / の / 歌 / を / 聞いた
        val initialTopSegments = listOf(
            seg("きょう", "今日", 0, 3),
            seg("は", "は", 3, 1),
            seg("しうん", "紫雲", 4, 3),
            seg("すみか", "栖", 7, 3),
            seg("の", "の", 10, 1),
            seg("うた", "歌", 11, 2),
            seg("を", "を", 13, 1),
            seg("きいた", "聞いた", 14, 3),
        )
        val tailSegments = listOf(
            seg("の", "の", 0, 1),
            seg("うた", "歌", 1, 2),
            seg("を", "を", 3, 1),
            seg("きいた", "聞いた", 4, 3),
        )

        val session = ConversionLearningSession()
        session.beginIfNeeded(
            reading = "きょうはしうんすみかのうたをきいた",
            initialTopSurface = "今日は紫雲栖の歌を聞いた",
            initialTopSegments = initialTopSegments,
        )
        session.record(fragment("きょうは", "今日は", index = 0))
        session.record(fragment("しうん", "紫雲", index = 0))
        session.record(fragment("すみ", "清", index = 1))
        session.record(fragment("か", "夏", index = 2))
        session.record(
            LearningFragment(
                reading = "のうたをきいた",
                output = "の歌を聞いた",
                candidateScore = 0,
                candidateIndex = 0,
                conversionSegments = tailSegments,
            )
        )

        val result = session.finish(learnFirstCandidate = false, timestamp = 600L)

        // 文全体ではなく、初期 1 位 `すみか -> 栖` を分割変更した最小不一致区間 `すみか -> 清夏` のみ学習する
        assertEquals(1, result.upsertEntries.size)
        val learned = result.upsertEntries.single()
        assertEquals("すみか", learned.input)
        assertEquals("清夏", learned.out)
        assertTrue(learned.isPhrase)
        assertTrue(("しうん" to "紫雲") in result.touchKeys)
    }

    @Test
    fun separatedCommitWhenEntireProperNounBoundaryCollapsesLearnsCombinedProperNounOnly() {
        // 初期 1 位の `しうんすみか` 全体で区切りが崩壊しているケース: し / うんす / みか
        val initialTopSegments = listOf(
            seg("きょう", "今日", 0, 3),
            seg("は", "は", 3, 1),
            seg("し", "市", 4, 1),
            seg("うんす", "運す", 5, 3),
            seg("みか", "実果", 8, 2),
            seg("の", "の", 10, 1),
            seg("うた", "歌", 11, 2),
        )
        val tailSegments = listOf(
            seg("の", "の", 0, 1),
            seg("うた", "歌", 1, 2),
        )

        val session = ConversionLearningSession()
        session.beginIfNeeded(
            reading = "きょうはしうんすみかのうた",
            initialTopSurface = "今日は市運す実果の歌",
            initialTopSegments = initialTopSegments,
        )
        session.record(fragment("きょうは", "今日は", index = 0))
        session.record(fragment("しうん", "紫雲", index = 0))
        session.record(fragment("すみ", "清", index = 0))
        session.record(fragment("か", "夏", index = 0))
        session.record(
            LearningFragment(
                reading = "のうた",
                output = "の歌",
                candidateScore = 0,
                candidateIndex = 0,
                conversionSegments = tailSegments,
            )
        )

        val result = session.finish(learnFirstCandidate = false, timestamp = 650L)

        assertEquals(1, result.upsertEntries.size)
        val learned = result.upsertEntries.single()
        assertEquals("しうんすみか", learned.input)
        assertEquals("紫雲清夏", learned.out)
        assertTrue(learned.isPhrase)
    }

    @Test
    fun firstCandidateSelectionDoesNotUpsertButReturnsTouchKeysForLruFreshness() {
        val segments = listOf(
            seg("しうんすみか", "紫雲清夏", 0, 6, leftId = 1851, rightId = 1851, cost = 3200),
            seg("の", "の", 6, 1, leftId = 20, rightId = 20, cost = 1000),
            seg("うた", "歌", 7, 2, leftId = 30, rightId = 30, cost = 3000),
        )

        val session = ConversionLearningSession()
        session.beginIfNeeded(
            reading = "しうんすみかのうた",
            initialTopSurface = "紫雲清夏の歌",
            initialTopSegments = segments,
        )
        session.record(
            LearningFragment(
                reading = "しうんすみかのうた",
                output = "紫雲清夏の歌",
                candidateScore = 0,
                candidateIndex = 0,
                conversionSegments = segments,
                topCandidateSurface = "紫雲清夏の歌",
                topCandidateSegments = segments,
            )
        )

        val result = session.finish(learnFirstCandidate = false, timestamp = 700L)

        assertTrue(result.upsertEntries.isEmpty())
        assertTrue(("しうんすみか" to "紫雲清夏") in result.touchKeys)
        assertTrue(("うた" to "歌") in result.touchKeys)
        assertTrue(("しうんすみかのうた" to "紫雲清夏の歌") in result.touchKeys)
    }

    @Test
    fun separatedConversionWithoutInitialSegmentsFallsBackToCombinedPhraseEvenWhenAllFirst() {
        val session = ConversionLearningSession()
        session.beginIfNeeded("しうんすみか")
        session.record(fragment("しうん", "紫雲", index = 0))
        session.record(fragment("すみ", "清", index = 0))
        session.record(fragment("か", "夏", index = 0))

        val result = session.finish(learnFirstCandidate = false, timestamp = 123L)

        assertEquals(1, result.upsertEntries.size)
        val phrase = result.upsertEntries.single()
        assertEquals("しうんすみか", phrase.input)
        assertEquals("紫雲清夏", phrase.out)
        assertTrue(phrase.isPhrase)
    }

    @Test
    fun hiraganaOnlyCandidateIsLearnedWhenOpeningKanjiTopCandidateWithPosIds() {
        val session = ConversionLearningSession()
        session.beginIfNeeded("ありがとう")
        session.record(
            LearningFragment(
                reading = "ありがとう",
                output = "ありがとう",
                candidateScore = 4000,
                candidateIndex = 1,
                leftId = 21,
                rightId = 21,
                topCandidateSurface = "有難う",
            )
        )

        val result = session.finish(learnFirstCandidate = false, timestamp = 350L)

        assertEquals(listOf("ありがとう" to "ありがとう"), result.upsertEntries.map { it.input to it.out })
        assertEquals(21.toShort(), result.upsertEntries.single().leftId)
        assertEquals(21.toShort(), result.upsertEntries.single().rightId)
    }

    @Test
    fun hiraganaFallbackCandidateWithoutPosIdsIsNotLearnedAndTouchesExistingInstead() {
        val session = ConversionLearningSession()
        session.beginIfNeeded("ありがとう")
        session.record(
            LearningFragment(
                reading = "ありがとう",
                output = "ありがとう",
                candidateScore = 6000,
                candidateIndex = 2,
                leftId = null,
                rightId = null,
                topCandidateSurface = "有難う",
            )
        )

        val result = session.finish(learnFirstCandidate = false, timestamp = 355L)

        assertTrue(result.upsertEntries.isEmpty())
        assertTrue(("ありがとう" to "ありがとう") in result.touchKeys)
    }

    @Test
    fun hiraganaOnlyCandidateIsNotLearnedWhenTopCandidateIsAlreadyHiragana() {
        val session = ConversionLearningSession()
        session.beginIfNeeded("ありがとう", initialTopSurface = "ありがとう")
        session.record(
            LearningFragment(
                reading = "ありがとう",
                output = "ありがとう",
                candidateScore = 4000,
                candidateIndex = 0,
                topCandidateSurface = "ありがとう",
            )
        )

        val result = session.finish(learnFirstCandidate = true, timestamp = 360L)

        assertTrue(result.upsertEntries.isEmpty())
    }

    @Test
    fun openingKanjiToHiraganaInSentenceLearnsOpenedWordsIncludingSingleCharStem() {
        val topSegments = listOf(
            seg("きょう", "今日", 0, 3),
            seg("は", "は", 3, 1),
            seg("い", "良", 4, 1, leftId = 10, rightId = 10, cost = 4000),
            seg("い", "い", 5, 1, leftId = 11, rightId = 11, cost = 1000),
            seg("ひ", "日", 6, 1),
            seg("ありがとう", "有難う", 7, 5, leftId = 20, rightId = 20, cost = 3500),
        )
        val selectedSegments = listOf(
            seg("きょう", "今日", 0, 3),
            seg("は", "は", 3, 1),
            seg("い", "い", 4, 1, leftId = 12, rightId = 12, cost = 4200),
            seg("い", "い", 5, 1, leftId = 11, rightId = 11, cost = 1000),
            seg("ひ", "日", 6, 1),
            seg("ありがとう", "ありがとう", 7, 5, leftId = 21, rightId = 21, cost = 3800),
        )

        val session = ConversionLearningSession()
        session.beginIfNeeded(
            reading = "きょうはいいひありがとう",
            initialTopSurface = "今日は良い日有難う",
            initialTopSegments = topSegments,
        )
        session.record(
            LearningFragment(
                reading = "きょうはいいひありがとう",
                output = "今日はいい日ありがとう",
                candidateScore = 1,
                candidateIndex = 1,
                conversionSegments = selectedSegments,
                topCandidateSurface = "今日は良い日有難う",
                topCandidateSegments = topSegments,
            )
        )

        val result = session.finish(learnFirstCandidate = false, timestamp = 370L)

        assertEquals(
            listOf("い" to "い", "ありがとう" to "ありがとう"),
            result.upsertEntries.map { it.input to it.out },
        )
        assertTrue(("きょう" to "今日") in result.touchKeys)
        assertTrue(("は" to "は") in result.touchKeys)
    }

    @Test
    fun openingSingleKanjiTokenSplitIntoStemAndEndingLearnsOnlyOpenedStemWithPosIds() {
        val topSegments = listOf(
            seg("できます", "出来ます", 0, 4, leftId = 39, rightId = 39),
        )
        val selectedSegments = listOf(
            seg("でき", "でき", 0, 2, leftId = 40, rightId = 40),
            seg("ます", "ます", 2, 2, leftId = 41, rightId = 41),
        )

        val session = ConversionLearningSession()
        session.beginIfNeeded(
            reading = "できます",
            initialTopSurface = "出来ます",
            initialTopSegments = topSegments,
        )
        session.record(
            LearningFragment(
                reading = "できます",
                output = "できます",
                candidateScore = 1,
                candidateIndex = 1,
                conversionSegments = selectedSegments,
                topCandidateSurface = "出来ます",
                topCandidateSegments = topSegments,
            )
        )

        val result = session.finish(learnFirstCandidate = false, timestamp = 380L)

        assertEquals(listOf("でき" to "でき"), result.upsertEntries.map { it.input to it.out })
        assertEquals(40.toShort(), result.upsertEntries.single().leftId)
        assertEquals(40.toShort(), result.upsertEntries.single().rightId)
    }

    @Test
    fun clauseReboundaryWithHiraganaNounDoesNotLearnCollateralParticle() {
        val topSegments = listOf(
            seg("ここ", "ここ", 0, 2),
            seg("で", "で", 2, 1),
            seg("はきもの", "履物", 3, 4),
            seg("を", "を", 7, 1),
            seg("ぬぐ", "脱ぐ", 8, 2),
        )
        val selectedSegments = listOf(
            seg("ここ", "ここ", 0, 2),
            seg("では", "では", 2, 2),
            seg("きもの", "きもの", 4, 3),
            seg("を", "を", 7, 1),
            seg("ぬぐ", "脱ぐ", 8, 2),
        )

        val session = ConversionLearningSession()
        session.beginIfNeeded(
            reading = "ここではきものをぬぐ",
            initialTopSurface = "ここで履物を脱ぐ",
            initialTopSegments = topSegments,
        )
        session.record(
            LearningFragment(
                reading = "ここではきものをぬぐ",
                output = "ここではきものを脱ぐ",
                candidateScore = 1,
                candidateIndex = 1,
                conversionSegments = selectedSegments,
                topCandidateSurface = "ここで履物を脱ぐ",
                topCandidateSegments = topSegments,
            )
        )

        val result = session.finish(learnFirstCandidate = false, timestamp = 385L)

        assertTrue(result.upsertEntries.isEmpty())
    }

    @Test
    fun openingSingleWordWithoutInitialTopSegmentsLearnsOpenedSegmentOnly() {
        val selectedSegments = listOf(
            seg("きょう", "今日", 0, 3),
            seg("は", "は", 3, 1),
            seg("ありがとう", "ありがとう", 4, 5),
        )

        val session = ConversionLearningSession()
        session.beginIfNeeded(
            reading = "きょうはありがとう",
            initialTopSurface = "今日は有難う",
        )
        session.record(
            LearningFragment(
                reading = "きょうはありがとう",
                output = "今日はありがとう",
                candidateScore = 1,
                candidateIndex = 1,
                conversionSegments = selectedSegments,
                topCandidateSurface = "今日は有難う",
            )
        )

        val result = session.finish(learnFirstCandidate = false, timestamp = 390L)

        assertEquals(listOf("ありがとう" to "ありがとう"), result.upsertEntries.map { it.input to it.out })
    }

    @Test
    fun singleNonSegmentedCandidateWithDifferentSurfaceAtSecondRankIsStillLearned() {
        val session = ConversionLearningSession()
        session.beginIfNeeded("えがお")
        session.record(
            LearningFragment(
                reading = "えがお",
                output = "😊",
                candidateScore = 4000,
                candidateIndex = 1,
                conversionSegments = emptyList(),
                topCandidateSurface = "笑顔",
            )
        )

        val result = session.finish(learnFirstCandidate = false, timestamp = 400L)

        assertEquals(listOf("えがお" to "😊"), result.upsertEntries.map { it.input to it.out })
    }

    private fun fragment(reading: String, output: String, index: Int) = LearningFragment(
        reading = reading,
        output = output,
        candidateScore = 40_000,
        candidateIndex = index,
    )

    private fun seg(
        reading: String,
        surface: String,
        start: Int,
        length: Int,
        leftId: Short = 100,
        rightId: Short = 100,
        cost: Int = 3000,
    ) = CandidateConversionSegment(
        reading = reading,
        surface = surface,
        start = start,
        length = length,
        leftId = leftId,
        rightId = rightId,
        wordCost = cost,
    )
}
