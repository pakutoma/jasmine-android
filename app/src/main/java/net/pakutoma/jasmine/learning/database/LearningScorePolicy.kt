package net.pakutoma.jasmine.learning.database

object LearningScorePolicy {
    private const val REINFORCEMENT = 1500
    private const val DEFAULT_BASE_SCORE = 3000
    private const val MIN_MEANINGFUL_CANDIDATE_SCORE = 100

    fun initial(candidateScore: Int, candidateIndex: Int): Int =
        (candidateScore - 500L * candidateIndex.coerceAtLeast(0))
            .coerceIn(0L, Int.MAX_VALUE.toLong())
            .toInt()

    /**
     * 単語単位の学習エントリ用初期スコア。
     * Jasmine 変換候補のスコアは 0..N の順位値であるため、構成語の元コストが取得できる場合はそれを優先し、
     * 取得できない場合も極小値で 0 に潰れないよう基準スコアへフォールバックする。
     */
    fun segmentInitial(wordCost: Int?, candidateScore: Int, candidateIndex: Int): Int {
        val baseScore = when {
            wordCost != null && wordCost > 0 -> wordCost
            candidateScore >= MIN_MEANINGFUL_CANDIDATE_SCORE -> candidateScore
            else -> DEFAULT_BASE_SCORE
        }
        return initial(baseScore, candidateIndex)
    }

    fun phrase(fragmentScores: List<Int>): Int =
        fragmentScores.takeIf { it.isNotEmpty() }
            ?.map(Int::toLong)
            ?.average()
            ?.toLong()
            ?.coerceIn(0L, Int.MAX_VALUE.toLong())
            ?.toInt()
            ?: DEFAULT_BASE_SCORE

    fun reinforce(existingScore: Int, incomingScore: Int): Int =
        (minOf(existingScore, incomingScore).toLong() - REINFORCEMENT)
            .coerceAtLeast(0L)
            .toInt()
}
