package net.pakutoma.jasmine.learning.session

import net.pakutoma.jasmine.converter.candidate.CandidateConversionSegment
import net.pakutoma.jasmine.learning.database.LearnEntity
import net.pakutoma.jasmine.learning.database.LearningScorePolicy

data class LearningFragment(
    val reading: String,
    val output: String,
    val candidateScore: Int,
    val candidateIndex: Int,
    val leftId: Short? = null,
    val rightId: Short? = null,
    val explicitlySelected: Boolean = false,
    val conversionSegments: List<CandidateConversionSegment> = emptyList(),
    val topCandidateSurface: String? = null,
    val topCandidateSegments: List<CandidateConversionSegment> = emptyList(),
)

/**
 * 1 回の変換確定セッションから得られた学習結果。
 * - [upsertEntries]: 新規登録・強化する単語（または分割確定で生じた最小不一致フレーズ）
 * - [touchKeys]: 新規登録はしないが、既に学習済みなら LRU 鮮度 (`lastUsedAt`) を更新する `(input, out)` キー
 */
data class LearningSessionResult(
    val upsertEntries: List<LearnEntity> = emptyList(),
    val touchKeys: List<Pair<String, String>> = emptyList(),
) {
    val isEmpty: Boolean
        get() = upsertEntries.isEmpty() && touchKeys.isEmpty()
}

/** Collects every committed fragment until the original reading has been fully committed. */
class ConversionLearningSession {
    private var originalReading: String? = null
    private var initialTopSurface: String? = null
    private var initialTopSegments: List<CandidateConversionSegment> = emptyList()
    private val fragments = mutableListOf<LearningFragment>()

    val isActive: Boolean
        get() = originalReading != null

    fun beginIfNeeded(
        reading: String,
        initialTopSurface: String? = null,
        initialTopSegments: List<CandidateConversionSegment> = emptyList(),
    ) {
        if (originalReading == null && reading.isNotEmpty()) {
            originalReading = reading
            this.initialTopSurface = initialTopSurface
            this.initialTopSegments = initialTopSegments
        }
    }

    fun record(fragment: LearningFragment) {
        if (originalReading == null || fragment.reading.isEmpty() || fragment.output.isEmpty()) return
        fragments += fragment
    }

    fun finish(
        learnFirstCandidate: Boolean = false,
        timestamp: Long = System.currentTimeMillis(),
    ): LearningSessionResult {
        val reading = originalReading
        val topSurface = initialTopSurface
        val topSegments = initialTopSegments
        val recorded = fragments.toList()
        cancel()
        if (reading.isNullOrEmpty() || recorded.isEmpty()) return LearningSessionResult()

        val upsertEntries = mutableListOf<LearnEntity>()
        val touchKeys = mutableListOf<Pair<String, String>>()

        val combinedReading = recorded.joinToString(separator = "") { it.reading }
        val combinedOutput = recorded.joinToString(separator = "") { it.output }
        val effectiveTopSegments = when {
            topSegments.isNotEmpty() -> topSegments
            recorded.size == 1 -> recorded[0].topCandidateSegments
            else -> emptyList()
        }

        val committedTokens = expandCommittedTokens(recorded)
        val canUseSyncDiff = effectiveTopSegments.isNotEmpty() &&
            coversFullRange(effectiveTopSegments, combinedReading.length) &&
            committedTokens.isNotEmpty() &&
            committedTokens.first().start == 0 &&
            committedTokens.last().end == combinedReading.length

        if (canUseSyncDiff) {
            finishWithSyncSpanDiff(
                recorded = recorded,
                topSegments = effectiveTopSegments,
                committedTokens = committedTokens,
                combinedReading = combinedReading,
                combinedOutput = combinedOutput,
                learnFirstCandidate = learnFirstCandidate,
                timestamp = timestamp,
                upsertEntries = upsertEntries,
                touchKeys = touchKeys,
            )
        } else {
            finishWithoutInitialTopSegments(
                recorded = recorded,
                topSurface = topSurface ?: recorded.singleOrNull()?.topCandidateSurface,
                combinedReading = combinedReading,
                combinedOutput = combinedOutput,
                learnFirstCandidate = learnFirstCandidate,
                timestamp = timestamp,
                upsertEntries = upsertEntries,
                touchKeys = touchKeys,
            )
        }

        val dedupedUpserts = upsertEntries
            .filter { isNonBlankPair(it.input, it.out) }
            .distinctBy { it.input to it.out }
        val upsertedKeySet = dedupedUpserts.mapTo(HashSet(dedupedUpserts.size * 2)) { it.input to it.out }
        val dedupedTouches = touchKeys.asSequence()
            .filter { (input, output) ->
                input.isNotBlank() && output.isNotBlank() && (input to output) !in upsertedKeySet
            }
            .distinct()
            .toList()

        return LearningSessionResult(
            upsertEntries = dedupedUpserts,
            touchKeys = dedupedTouches,
        )
    }

    fun cancel() {
        originalReading = null
        initialTopSurface = null
        initialTopSegments = emptyList()
        fragments.clear()
    }

    /**
     * セッション開始時の 1 位構成語列と、最終確定されたトークン列の読み境界が揃う最小区間（同期区間）ごとに
     * 表記を比較する。
     * - 一致区間: 新規登録せず既存学習語の LRU 鮮度更新 (`touchKeys`) のみ。
     * - 不一致区間（複数断片にまたがる）: 最小不一致スパンを結合フレーズとして学習（例: `すみか -> 清夏`）。
     * - 不一致区間（単一断片内）: `reading != surface` の構成語（例: `きもの -> 着物`）、および
     *   1 位では非ひらがな表記だった語を明示的にひらがなへ開いた構成語（例: `有難う -> ありがとう`、`良い -> いい`）
     *   を単語単位で学習し、文節区切り変更に伴う巻き添え助詞（例: `では -> では`）は除外する。
     */
    private fun finishWithSyncSpanDiff(
        recorded: List<LearningFragment>,
        topSegments: List<CandidateConversionSegment>,
        committedTokens: List<CommittedToken>,
        combinedReading: String,
        combinedOutput: String,
        learnFirstCandidate: Boolean,
        timestamp: Long,
        upsertEntries: MutableList<LearnEntity>,
        touchKeys: MutableList<Pair<String, String>>,
    ) {
        val totalLen = combinedReading.length
        val singleFirstUnchanged = recorded.size == 1 &&
            !learnFirstCandidate &&
            !recorded[0].explicitlySelected &&
            recorded[0].candidateIndex == 0

        if (singleFirstUnchanged) {
            committedTokens.forEach { touchKeys += it.reading to it.surface }
            touchKeys += combinedReading to combinedOutput
            return
        }

        val topEnds = topSegments.mapTo(HashSet(topSegments.size * 2)) { it.start + it.length }
        val committedEnds = committedTokens.mapTo(HashSet(committedTokens.size * 2)) { it.end }
        val syncPoints = (topEnds intersect committedEnds).sorted()

        var spanStart = 0
        for (spanEnd in syncPoints) {
            if (spanEnd <= spanStart) continue
            val topInSpan = topSegments.filter { it.start >= spanStart && (it.start + it.length) <= spanEnd }
            val committedInSpan = committedTokens.filter { it.start >= spanStart && it.end <= spanEnd }
            if (committedInSpan.isEmpty()) {
                spanStart = spanEnd
                continue
            }

            val topSurface = topInSpan.joinToString(separator = "") { it.surface }
            val committedSurface = committedInSpan.joinToString(separator = "") { it.surface }
            val spanReading = committedInSpan.joinToString(separator = "") { it.reading }

            if (topSurface == committedSurface) {
                if (learnFirstCandidate) {
                    committedInSpan.forEach { token ->
                        if (isConvertedPair(token.reading, token.surface)) {
                            upsertEntries += token.toEntity(timestamp = timestamp)
                        }
                    }
                } else {
                    committedInSpan.forEach { touchKeys += it.reading to it.surface }
                    if (committedInSpan.size > 1) {
                        touchKeys += spanReading to committedSurface
                    }
                }
            } else {
                val distinctFragments = committedInSpan.map { it.fragmentIndex }.distinct()
                if (distinctFragments.size > 1) {
                    if (isEligibleCombinedPhrase(spanReading, committedSurface)) {
                        upsertEntries += LearnEntity(
                            input = spanReading,
                            out = committedSurface,
                            score = LearningScorePolicy.phrase(
                                committedInSpan.map {
                                    LearningScorePolicy.segmentInitial(
                                        wordCost = it.wordCost,
                                        candidateScore = it.candidateScore,
                                        candidateIndex = it.candidateIndex,
                                    )
                                }
                            ),
                            leftId = committedInSpan.first().leftId,
                            rightId = committedInSpan.last().rightId,
                            usageCount = 1,
                            lastUsedAt = timestamp,
                            isPhrase = true,
                        )
                    } else {
                        committedInSpan.forEach { token ->
                            if (isConvertedPair(token.reading, token.surface)) {
                                upsertEntries += token.toEntity(timestamp = timestamp)
                            }
                        }
                    }
                } else {
                    val openedIdentityToken = resolveOpenedIdentityToken(
                        topInSpan = topInSpan,
                        topSurface = topSurface,
                        committedInSpan = committedInSpan,
                        spanReading = spanReading,
                        committedSurface = committedSurface,
                    )
                    committedInSpan.forEach { token ->
                        if (isConvertedPair(token.reading, token.surface) || token === openedIdentityToken) {
                            upsertEntries += token.toEntity(timestamp = timestamp)
                        } else {
                            touchKeys += token.reading to token.surface
                        }
                    }
                }
            }

            spanStart = spanEnd
        }

        if (committedTokens.size > 1 && totalLen > 0) {
            touchKeys += combinedReading to combinedOutput
        }
    }

    private fun finishWithoutInitialTopSegments(
        recorded: List<LearningFragment>,
        topSurface: String?,
        combinedReading: String,
        combinedOutput: String,
        learnFirstCandidate: Boolean,
        timestamp: Long,
        upsertEntries: MutableList<LearnEntity>,
        touchKeys: MutableList<Pair<String, String>>,
    ) {
        for (fragment in recorded) {
            val isLearnable = learnFirstCandidate || fragment.explicitlySelected || fragment.candidateIndex != 0
            if (!isLearnable) {
                collectTouchKeys(fragment, touchKeys)
                continue
            }

            val effectiveTopSurface = fragment.topCandidateSurface ?: if (recorded.size == 1) topSurface else null
            val segments = fragment.conversionSegments
            if (segments.isNotEmpty()) {
                val diffResult = splitDiffSegmentsBySurface(
                    fragment = fragment,
                    segments = segments,
                    topSurface = effectiveTopSurface,
                )
                val targetSegments = when {
                    diffResult.diff.isNotEmpty() -> diffResult.diff
                    learnFirstCandidate -> segments
                    else -> emptyList()
                }
                val openedIdentitySegment = if (
                    diffResult.diff.size == 1 &&
                    diffResult.topDiffSurface != null &&
                    diffResult.topDiffSurface.isNotEmpty() &&
                    diffResult.topDiffSurface != diffResult.diff[0].reading &&
                    diffResult.diff[0].reading == diffResult.diff[0].surface
                ) {
                    diffResult.diff[0].takeIf {
                        isNonBlankPair(it.reading, it.surface) && it.leftId != null && it.rightId != null
                    }
                } else {
                    null
                }
                for (segment in targetSegments) {
                    if (isConvertedPair(segment.reading, segment.surface) || segment === openedIdentitySegment) {
                        upsertEntries += LearnEntity(
                            input = segment.reading,
                            out = segment.surface,
                            score = LearningScorePolicy.segmentInitial(
                                wordCost = segment.wordCost,
                                candidateScore = fragment.candidateScore,
                                candidateIndex = fragment.candidateIndex,
                            ),
                            leftId = segment.leftId,
                            rightId = segment.rightId,
                            usageCount = 1,
                            lastUsedAt = timestamp,
                            isPhrase = false,
                        )
                    }
                }
                diffResult.unchanged.forEach { segment ->
                    if (segment.reading.isNotEmpty() && segment.surface.isNotEmpty()) {
                        touchKeys += segment.reading to segment.surface
                    }
                }
                if (segments.size > 1) {
                    touchKeys += fragment.reading to fragment.output
                }
            } else if (
                isConvertedPair(fragment.reading, fragment.output) ||
                isOpenedIdentityFragment(fragment, effectiveTopSurface)
            ) {
                upsertEntries += fragment.toEntity(timestamp = timestamp, isPhrase = false)
            } else {
                touchKeys += fragment.reading to fragment.output
            }
        }

        if (recorded.size > 1) {
            if (isEligibleCombinedPhrase(combinedReading, combinedOutput)) {
                upsertEntries += LearnEntity(
                    input = combinedReading,
                    out = combinedOutput,
                    score = phraseScore(recorded),
                    leftId = recorded.first().leftId,
                    rightId = recorded.last().rightId,
                    usageCount = 1,
                    lastUsedAt = timestamp,
                    isPhrase = true,
                )
            } else if (combinedReading.isNotEmpty() && combinedOutput.isNotEmpty()) {
                touchKeys += combinedReading to combinedOutput
            }
        }
    }

    private fun expandCommittedTokens(recorded: List<LearningFragment>): List<CommittedToken> {
        val out = ArrayList<CommittedToken>(recorded.size * 2)
        var offset = 0
        recorded.forEachIndexed { fragIdx, fragment ->
            val segments = fragment.conversionSegments
            if (segments.isNotEmpty() && coversFullRange(segments, fragment.reading.length)) {
                for (segment in segments) {
                    out += CommittedToken(
                        start = offset + segment.start,
                        end = offset + segment.start + segment.length,
                        reading = segment.reading,
                        surface = segment.surface,
                        leftId = segment.leftId,
                        rightId = segment.rightId,
                        wordCost = segment.wordCost,
                        candidateScore = fragment.candidateScore,
                        candidateIndex = fragment.candidateIndex,
                        fragmentIndex = fragIdx,
                    )
                }
            } else {
                out += CommittedToken(
                    start = offset,
                    end = offset + fragment.reading.length,
                    reading = fragment.reading,
                    surface = fragment.output,
                    leftId = fragment.leftId,
                    rightId = fragment.rightId,
                    wordCost = null,
                    candidateScore = fragment.candidateScore,
                    candidateIndex = fragment.candidateIndex,
                    fragmentIndex = fragIdx,
                )
            }
            offset += fragment.reading.length
        }
        return out
    }

    private fun coversFullRange(
        segments: List<CandidateConversionSegment>,
        expectedLength: Int,
    ): Boolean {
        if (segments.isEmpty() || expectedLength <= 0) return false
        var cursor = 0
        for (segment in segments) {
            if (segment.start != cursor || segment.length <= 0) return false
            cursor += segment.length
        }
        return cursor == expectedLength
    }

    private fun collectTouchKeys(
        fragment: LearningFragment,
        out: MutableList<Pair<String, String>>,
    ) {
        for (segment in fragment.conversionSegments) {
            if (segment.reading.isNotEmpty() && segment.surface.isNotEmpty()) {
                out += segment.reading to segment.surface
            }
        }
        out += fragment.reading to fragment.output
    }

    private fun resolveOpenedIdentityToken(
        topInSpan: List<CandidateConversionSegment>,
        topSurface: String,
        committedInSpan: List<CommittedToken>,
        spanReading: String,
        committedSurface: String,
    ): CommittedToken? {
        if (spanReading.isBlank() || committedSurface != spanReading || topSurface == spanReading) {
            return null
        }
        if (committedInSpan.size == 1) {
            return committedInSpan[0].takeIf {
                isNonBlankPair(it.reading, it.surface) && it.leftId != null && it.rightId != null
            }
        }
        if (topInSpan.size != 1) return null

        var prefixCount = 0
        var prefixCursor = 0
        while (prefixCount < committedInSpan.size) {
            val surface = committedInSpan[prefixCount].surface
            if (surface.isEmpty() || !topSurface.startsWith(surface, startIndex = prefixCursor)) {
                break
            }
            prefixCursor += surface.length
            prefixCount++
        }

        var suffixCount = 0
        var suffixEnd = topSurface.length
        while (prefixCount + suffixCount < committedInSpan.size) {
            val surface = committedInSpan[committedInSpan.size - 1 - suffixCount].surface
            val candidateStart = suffixEnd - surface.length
            if (
                surface.isEmpty() ||
                candidateStart < prefixCursor ||
                !topSurface.regionMatches(candidateStart, surface, 0, surface.length)
            ) {
                break
            }
            suffixEnd = candidateStart
            suffixCount++
        }

        val diffStart = prefixCount
        val diffEnd = committedInSpan.size - suffixCount
        if (diffEnd - diffStart != 1) return null
        val candidate = committedInSpan[diffStart]
        val topDiff = topSurface.substring(prefixCursor, suffixEnd)
        if (topDiff.isEmpty() || topDiff == candidate.reading) return null
        return candidate.takeIf {
            isNonBlankPair(it.reading, it.surface) && it.leftId != null && it.rightId != null
        }
    }

    private fun isOpenedIdentityFragment(
        fragment: LearningFragment,
        topSurface: String?,
    ): Boolean =
        isNonBlankPair(fragment.reading, fragment.output) &&
            fragment.reading == fragment.output &&
            fragment.leftId != null &&
            fragment.rightId != null &&
            !topSurface.isNullOrEmpty() &&
            topSurface != fragment.reading

    private fun splitDiffSegmentsBySurface(
        fragment: LearningFragment,
        segments: List<CandidateConversionSegment>,
        topSurface: String?,
    ): SurfaceDiffResult {
        if (topSurface.isNullOrEmpty()) {
            return SurfaceDiffResult(diff = segments, unchanged = emptyList(), topDiffSurface = null)
        }
        if (topSurface == fragment.output) {
            return SurfaceDiffResult(diff = emptyList(), unchanged = segments, topDiffSurface = "")
        }

        var prefixCount = 0
        var prefixCursor = 0
        while (prefixCount < segments.size) {
            val surface = segments[prefixCount].surface
            if (surface.isEmpty() || !topSurface.startsWith(surface, startIndex = prefixCursor)) {
                break
            }
            prefixCursor += surface.length
            prefixCount++
        }

        var suffixCount = 0
        var suffixEnd = topSurface.length
        while (prefixCount + suffixCount < segments.size) {
            val surface = segments[segments.size - 1 - suffixCount].surface
            val candidateStart = suffixEnd - surface.length
            if (
                surface.isEmpty() ||
                candidateStart < prefixCursor ||
                !topSurface.regionMatches(candidateStart, surface, 0, surface.length)
            ) {
                break
            }
            suffixEnd = candidateStart
            suffixCount++
        }

        val diffStart = prefixCount
        val diffEnd = segments.size - suffixCount
        val diff = segments.subList(diffStart, diffEnd)
        val unchanged = ArrayList<CandidateConversionSegment>(prefixCount + suffixCount)
        unchanged.addAll(segments.subList(0, diffStart))
        unchanged.addAll(segments.subList(diffEnd, segments.size))
        return SurfaceDiffResult(
            diff = diff,
            unchanged = unchanged,
            topDiffSurface = topSurface.substring(prefixCursor, suffixEnd),
        )
    }

    private fun isNonBlankPair(reading: String, output: String): Boolean =
        reading.isNotBlank() && output.isNotBlank()

    /**
     * 読みと表記が異なる通常の変換語ペアかを判定する。
     * 読みと表記が同一（ひらがなそのまま）の語は、初期 1 位の非ひらがな表記から開いた場合のみ別途許可する。
     */
    private fun isConvertedPair(reading: String, output: String): Boolean =
        isNonBlankPair(reading, output) && reading != output

    private fun isEligibleCombinedPhrase(reading: String, output: String): Boolean {
        if (!isConvertedPair(reading, output)) return false
        if (reading.length > MAX_COMBINED_PHRASE_READING_LENGTH) return false
        return output.none { it in SENTENCE_PUNCTUATION_CHARS }
    }

    private fun CommittedToken.toEntity(timestamp: Long) = LearnEntity(
        input = reading,
        out = surface,
        score = LearningScorePolicy.segmentInitial(
            wordCost = wordCost,
            candidateScore = candidateScore,
            candidateIndex = candidateIndex,
        ),
        leftId = leftId,
        rightId = rightId,
        usageCount = 1,
        lastUsedAt = timestamp,
        isPhrase = false,
    )

    private fun LearningFragment.toEntity(timestamp: Long, isPhrase: Boolean) = LearnEntity(
        input = reading,
        out = output,
        score = LearningScorePolicy.segmentInitial(
            wordCost = null,
            candidateScore = candidateScore,
            candidateIndex = candidateIndex,
        ),
        leftId = leftId,
        rightId = rightId,
        usageCount = 1,
        lastUsedAt = timestamp,
        isPhrase = isPhrase,
    )

    private fun phraseScore(fragments: List<LearningFragment>): Int =
        LearningScorePolicy.phrase(
            fragments.map {
                LearningScorePolicy.segmentInitial(
                    wordCost = it.conversionSegments.singleOrNull()?.wordCost,
                    candidateScore = it.candidateScore,
                    candidateIndex = it.candidateIndex,
                )
            }
        )

    private data class SurfaceDiffResult(
        val diff: List<CandidateConversionSegment>,
        val unchanged: List<CandidateConversionSegment>,
        val topDiffSurface: String?,
    )

    private data class CommittedToken(
        val start: Int,
        val end: Int,
        val reading: String,
        val surface: String,
        val leftId: Short?,
        val rightId: Short?,
        val wordCost: Int?,
        val candidateScore: Int,
        val candidateIndex: Int,
        val fragmentIndex: Int,
    )

    companion object {
        const val MAX_COMBINED_PHRASE_READING_LENGTH = 24
        private val SENTENCE_PUNCTUATION_CHARS = setOf('、', '。', '，', '．', '\n', '\r')
    }
}
