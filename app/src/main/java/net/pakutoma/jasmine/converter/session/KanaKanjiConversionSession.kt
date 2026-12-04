package net.pakutoma.jasmine.converter.session

import net.pakutoma.jasmine.converter.candidate.Candidate
import net.pakutoma.jasmine.converter.engine.KanaKanjiEngine
import net.pakutoma.jasmine.converter.engine.PredictionConfig
import net.pakutoma.jasmine.repository.LearnRepository
import net.pakutoma.jasmine.repository.UserDictionaryRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class CandidateQueryMode {
    NO_TAB_DEFAULT,
    PREDICTION,
    CONVERSION,
    EISUKANA,
}

data class KanaKanjiQueryRequest(
    val input: String,
    val mode: CandidateQueryMode,
    val n: Int,
    val userDictionaryRepository: UserDictionaryRepository?,
    val learnRepository: LearnRepository?,
    val typoCorrectionJapaneseFlickEnabled: Boolean,
    val typoCorrectionQwertyEnglishEnabled: Boolean,
    val typoCorrectionOffsetScore: Int,
    val beamWidth: Int,
    val predictionConfig: PredictionConfig = PredictionConfig(),
    val fullSentenceResolver: KanaKanjiEngine.FullSentenceCandidateResolver? = null,
)

data class KanaKanjiQueryResult(
    val candidates: List<Candidate>,
    val jasminePrimaryCandidates: List<Candidate> = emptyList(),
)

/**
 * Serializes conversion requests for one InputConnection session.
 *
 * GraphBuilder and FindPath mutate the graph nodes while searching, so requests must not overlap.
 */
class KanaKanjiConversionSession(
    private val engine: KanaKanjiEngine,
) {
    private val mutex = Mutex()

    suspend fun query(request: KanaKanjiQueryRequest): KanaKanjiQueryResult = mutex.withLock {
        when (request.mode) {
            CandidateQueryMode.EISUKANA -> KanaKanjiQueryResult(
                candidates = engine.getCandidatesEnglishKana(
                    input = request.input,
                    predictionConfig = request.predictionConfig,
                ),
            )

            CandidateQueryMode.NO_TAB_DEFAULT -> queryOriginal(request)
            CandidateQueryMode.PREDICTION -> queryPrediction(request)
            CandidateQueryMode.CONVERSION -> queryConversion(request)
        }
    }

    /** 読み全体の格子語スナップショット。独立した使い捨て格子で解く。 */
    suspend fun queryDraftLatticeWords(
        input: String,
        userDictionaryRepository: UserDictionaryRepository?,
        learnRepository: LearnRepository?,
        beamWidth: Int = 20,
        includeBeamPruned: Boolean = false,
    ): Pair<List<KanaKanjiEngine.DraftLatticeWord>, List<KanaKanjiEngine.DraftLatticeWord>?> =
        mutex.withLock {
            engine.getDraftLatticeWords(
                input = input,
                userDictionaryRepository = userDictionaryRepository,
                learnRepository = learnRepository,
                beamWidth = beamWidth,
                includeBeamPruned = includeBeamPruned,
            )
        }

    private suspend fun queryOriginal(request: KanaKanjiQueryRequest): KanaKanjiQueryResult =
        KanaKanjiQueryResult(
            candidates = engine.getCandidatesOriginal(
                input = request.input,
                n = request.n,
                userDictionaryRepository = request.userDictionaryRepository,
                learnRepository = request.learnRepository,
                enableTypoCorrectionJapaneseFlick = request.typoCorrectionJapaneseFlickEnabled,
                enableTypoCorrectionQwertyEnglish = request.typoCorrectionQwertyEnglishEnabled,
                typoCorrectionOffsetScore = request.typoCorrectionOffsetScore,
                beamWidth = request.beamWidth,
                predictionConfig = request.predictionConfig,
                fullSentenceResolver = request.fullSentenceResolver,
            ),
        )

    private suspend fun queryPrediction(request: KanaKanjiQueryRequest): KanaKanjiQueryResult =
        KanaKanjiQueryResult(
            candidates = engine.getCandidates(
                input = request.input,
                n = request.n,
                userDictionaryRepository = request.userDictionaryRepository,
                learnRepository = request.learnRepository,
                enableTypoCorrectionJapaneseFlick = request.typoCorrectionJapaneseFlickEnabled,
                enableTypoCorrectionQwertyEnglish = request.typoCorrectionQwertyEnglishEnabled,
                typoCorrectionOffsetScore = request.typoCorrectionOffsetScore,
                beamWidth = request.beamWidth,
                predictionConfig = request.predictionConfig,
                fullSentenceResolver = request.fullSentenceResolver,
            ),
        )

    private suspend fun queryConversion(request: KanaKanjiQueryRequest): KanaKanjiQueryResult =
        KanaKanjiQueryResult(
            candidates = engine.getCandidatesWithoutPrediction(
                input = request.input,
                n = request.n,
                userDictionaryRepository = request.userDictionaryRepository,
                learnRepository = request.learnRepository,
                typoCorrectionOffsetScore = request.typoCorrectionOffsetScore,
                beamWidth = request.beamWidth,
                predictionConfig = request.predictionConfig.copy(
                    japanesePredictionEnabled = false,
                    englishPredictionEnabled = false,
                ),
                fullSentenceResolver = request.fullSentenceResolver,
            ),
        )
}
