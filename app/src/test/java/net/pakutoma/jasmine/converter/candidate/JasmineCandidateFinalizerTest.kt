package net.pakutoma.jasmine.converter.candidate

import org.junit.Assert.assertEquals
import org.junit.Test

class JasmineCandidateFinalizerTest {

    @Test
    fun keepsUserDictionaryExactCandidateAtFirstWhenJasmineRanksItFirst() {
        val userCandidate = candidate("jasmine", type = CANDIDATE_TYPE_USER_DICTIONARY)
        val ordered = listOf(
            userCandidate,
            candidate("白馬"),
            candidate("ジャスミン"),
        )
        val jasmine = listOf(
            candidate("jasmine", score = 0),
            candidate("白馬", score = 1),
            candidate("ジャスミン", score = 2),
        )

        val result = JasmineCandidateFinalizer.finalize(
            orderedCandidates = ordered,
            jasminePrimaryCandidates = jasmine,
            userDictionaryExactCandidates = listOf(userCandidate),
        )

        assertEquals(listOf("jasmine", "白馬", "ジャスミン"), result.map { it.string })
    }

    @Test
    fun promotesUserDictionaryExactCandidateToFirstWhenJasmineRanksItSecond() {
        val userCandidate = candidate("jasmine", type = CANDIDATE_TYPE_USER_DICTIONARY)
        val ordered = listOf(
            userCandidate,
            candidate("白馬"),
            candidate("ジャスミン"),
        )
        val jasmine = listOf(
            candidate("白馬", score = 0),
            candidate("jasmine", score = 1),
            candidate("ジャスミン", score = 2),
        )

        val result = JasmineCandidateFinalizer.finalize(
            orderedCandidates = ordered,
            jasminePrimaryCandidates = jasmine,
            userDictionaryExactCandidates = listOf(userCandidate),
        )

        assertEquals(listOf("jasmine", "白馬", "ジャスミン"), result.map { it.string })
    }

    @Test
    fun promotesUserDictionaryExactCandidateToFirstWhenOutsideJasmineNBest() {
        val userCandidate = candidate("jasmine", type = CANDIDATE_TYPE_USER_DICTIONARY)
        val ordered = listOf(
            userCandidate,
            candidate("候補1"),
            candidate("候補2"),
            candidate("候補3"),
            candidate("候補4"),
            candidate("じゃすみん"),
        )
        val jasmine = listOf(
            candidate("候補1", score = 0),
            candidate("候補2", score = 1),
            candidate("候補3", score = 2),
            candidate("候補4", score = 3),
        )

        val result = JasmineCandidateFinalizer.finalize(
            orderedCandidates = ordered,
            jasminePrimaryCandidates = jasmine,
            userDictionaryExactCandidates = listOf(userCandidate),
        )

        assertEquals(
            listOf("jasmine", "候補1", "候補2", "候補3", "候補4", "じゃすみん"),
            result.map { it.string },
        )
        assertEquals(CANDIDATE_TYPE_USER_DICTIONARY, result[0].type)
    }

    @Test
    fun promotesUserDictionaryExactCandidateFromJasmineThirdToFirstWithoutDuplication() {
        val userCandidate = candidate("jasmine", type = CANDIDATE_TYPE_USER_DICTIONARY)
        val ordered = listOf(
            userCandidate,
            candidate("候補1"),
            candidate("候補2"),
            candidate("候補4"),
        )
        val jasmine = listOf(
            candidate("候補1", score = 0),
            candidate("候補2", score = 1),
            candidate("jasmine", score = 2),
            candidate("候補4", score = 3),
        )

        val result = JasmineCandidateFinalizer.finalize(
            orderedCandidates = ordered,
            jasminePrimaryCandidates = jasmine,
            userDictionaryExactCandidates = listOf(userCandidate),
        )

        assertEquals(listOf("jasmine", "候補1", "候補2", "候補4"), result.map { it.string })
    }

    @Test
    fun skipsFilteredOutUserDictionaryCandidate() {
        val ngUserCandidate = candidate("NG語", type = CANDIDATE_TYPE_USER_DICTIONARY)
        val ordered = listOf(candidate("候補1"), candidate("候補2"), candidate("候補3"))
        val jasmine = listOf(
            candidate("候補1", score = 0),
            candidate("候補2", score = 1),
            candidate("候補3", score = 2),
        )

        val result = JasmineCandidateFinalizer.finalize(
            orderedCandidates = ordered,
            jasminePrimaryCandidates = jasmine,
            userDictionaryExactCandidates = listOf(ngUserCandidate),
            isAllowed = { it.string != "NG語" },
        )

        assertEquals(listOf("候補1", "候補2", "候補3"), result.map { it.string })
    }

    @Test
    fun preservesJasmineConversionSegmentsWhenMergedWithOrderedCandidate() {
        val segments = listOf(
            CandidateConversionSegment(reading = "きょう", surface = "今日", start = 0, length = 3, leftId = 10, rightId = 10, wordCost = 3000),
            CandidateConversionSegment(reading = "は", surface = "は", start = 3, length = 1, leftId = 20, rightId = 20, wordCost = 1000),
        )
        val ordered = listOf(
            candidate("今日は", type = CANDIDATE_TYPE_LEARNED_DICTIONARY),
            candidate("京は"),
        )
        val jasmine = listOf(
            Candidate(
                string = "今日は",
                type = 1,
                length = 4u,
                score = 0,
                leftId = 10,
                rightId = 20,
                conversionSegments = segments,
            ),
            candidate("京は", score = 1),
        )

        val result = JasmineCandidateFinalizer.finalize(
            orderedCandidates = ordered,
            jasminePrimaryCandidates = jasmine,
            userDictionaryExactCandidates = emptyList(),
        )

        assertEquals(CANDIDATE_TYPE_LEARNED_DICTIONARY, result[0].type)
        assertEquals(segments, result[0].conversionSegments)
        assertEquals(10.toShort(), result[0].leftId)
        assertEquals(20.toShort(), result[0].rightId)
    }

    private fun candidate(
        surface: String,
        type: Byte = 1,
        score: Int = 1000,
    ): Candidate = Candidate(
        string = surface,
        type = type,
        length = surface.length.toUByte(),
        score = score,
    )
}
