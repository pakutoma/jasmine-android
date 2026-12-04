package net.pakutoma.jasmine.converter.engine

import android.content.Context
import android.os.Build
import androidx.core.text.isDigitsOnly
import net.pakutoma.jasmine.Louds.LOUDS
import net.pakutoma.jasmine.Louds.with_term_id.LOUDSWithTermId
import net.pakutoma.jasmine.convertFullWidthToHalfWidth
import net.pakutoma.jasmine.core.domain.extensions.toHankakuAlphabet
import net.pakutoma.jasmine.core.domain.extensions.toHankakuKatakana
import net.pakutoma.jasmine.symbol_keyboard.data.emoji.Emoji
import net.pakutoma.jasmine.symbol_keyboard.data.emoticon.Emoticon
import net.pakutoma.jasmine.symbol_keyboard.data.symbol.Symbol
import net.pakutoma.jasmine.dictionary.TokenArray
import net.pakutoma.jasmine.symbol_keyboard.domain.categorizeEmoji
import net.pakutoma.jasmine.symbol_keyboard.domain.sortByEmojiCategory
import net.pakutoma.jasmine.symbol_keyboard.domain.toEmoticonCategory
import net.pakutoma.jasmine.symbol_keyboard.domain.toSymbolCategory
import net.pakutoma.jasmine.hiraToKata
import net.pakutoma.jasmine.converter.ConnectionMatrix
import net.pakutoma.jasmine.converter.bitset.SuccinctBitVector
import net.pakutoma.jasmine.converter.candidate.CANDIDATE_TYPE_ERA
import net.pakutoma.jasmine.converter.candidate.CANDIDATE_TYPE_TIME
import net.pakutoma.jasmine.converter.candidate.Candidate
import net.pakutoma.jasmine.graph.MozcNodeType
import net.pakutoma.jasmine.graph.Node
import net.pakutoma.jasmine.converter.graph.GraphBuilder
import net.pakutoma.jasmine.converter.graph.GraphNodeDedupMode
import net.pakutoma.jasmine.converter.mozc.MozcBoundaryMode
import net.pakutoma.jasmine.converter.mozc.MozcNodeAttributeTable
import net.pakutoma.jasmine.converter.mozc.MozcSegmenter
import net.pakutoma.jasmine.converter.path_algorithm.FindPath
import net.pakutoma.jasmine.converter.trace.BoundaryTrace
import net.pakutoma.jasmine.converter.trace.CandidateTrace
import net.pakutoma.jasmine.converter.trace.ConversionTrace
import net.pakutoma.jasmine.converter.trace.ForwardDpTrace
import net.pakutoma.jasmine.converter.trace.GraphNodeTrace
import net.pakutoma.jasmine.converter.trace.PenaltyTrace
import net.pakutoma.jasmine.dictionary_override.DictionaryBinaryReader
import net.pakutoma.jasmine.dictionary_override.DictionaryCategory
import net.pakutoma.jasmine.dictionary_override.DictionaryCategoryLoadState
import net.pakutoma.jasmine.dictionary_override.DictionaryCompatibilityValidator
import net.pakutoma.jasmine.dictionary_override.DictionaryFileKey
import net.pakutoma.jasmine.dictionary_override.DictionaryFileRole
import net.pakutoma.jasmine.dictionary_override.DictionaryFileSpecs
import net.pakutoma.jasmine.dictionary_override.DictionaryOverrideStore
import net.pakutoma.jasmine.dictionary_override.DictionaryOverrideValidator
import net.pakutoma.jasmine.dictionary_override.DictionarySourceResolver
import net.pakutoma.jasmine.ime_service.extensions.addCommasToNumber
import net.pakutoma.jasmine.ime_service.extensions.containsDigit
import net.pakutoma.jasmine.ime_service.extensions.containsFullWidthNumber
import net.pakutoma.jasmine.ime_service.extensions.convertFullWidthAlnumToHalfWidth
import net.pakutoma.jasmine.ime_service.extensions.convertFullWidthNumbersToHalfWidth
import net.pakutoma.jasmine.ime_service.extensions.convertToKanjiNotation
import net.pakutoma.jasmine.ime_service.extensions.createValueBasedSymbolCandidates
import net.pakutoma.jasmine.ime_service.extensions.isAllEnglishLetters
import net.pakutoma.jasmine.ime_service.extensions.isAllFullWidthAscii
import net.pakutoma.jasmine.ime_service.extensions.isAllHalfWidthAscii
import net.pakutoma.jasmine.ime_service.extensions.replaceJapaneseCharactersForEnglish
import net.pakutoma.jasmine.ime_service.extensions.toFullWidth
import net.pakutoma.jasmine.ime_service.extensions.toKanji
import net.pakutoma.jasmine.ime_service.extensions.toNumber
import net.pakutoma.jasmine.ime_service.extensions.toNumberExponent
import net.pakutoma.jasmine.ime_service.extensions.toSubscriptDigits
import net.pakutoma.jasmine.ime_service.extensions.toSuperscriptDigits
import net.pakutoma.jasmine.repository.LearnRepository
import net.pakutoma.jasmine.repository.UserDictionaryRepository
import net.pakutoma.jasmine.toFullWidthDigitsEfficient
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import timber.log.Timber
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.ObjectInputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private const val POS_ID_COUNTER_GENERIC: Short = 2011
private const val POS_ID_COUNTER_TIME: Short = 2015
private const val POS_ID_NUMBER_ARABIC: Short = 2044
private const val POS_ID_NUMBER_SEPARATED: Short = 2045
private const val POS_ID_NUMBER_KANJI: Short = 2046

internal fun shouldIncludeSymbolEmojiReading(
    inputLength: Int,
    readingLength: Int,
    predictionConfig: PredictionConfig,
): Boolean = readingLength == inputLength || (
    predictionConfig.japanesePredictionEnabled &&
        predictionConfig.symbolEmojiEnabled &&
        predictionConfig.acceptsJapaneseReading(inputLength, readingLength)
    )

internal fun createJapaneseNumberValueBasedCandidates(
    input: String,
    showSymbolCandidates: Boolean = true,
): List<Candidate> {
    if (!showSymbolCandidates) return emptyList()
    val numberValue = input.toNumber()?.second?.toLongOrNull() ?: return emptyList()
    return createValueBasedSymbolCandidates(numberValue, input.length.toUByte())
}

class KanaKanjiEngine {

    private lateinit var graphBuilder: GraphBuilder
    private lateinit var findPath: FindPath
    private var dictionaryBinaryReader: DictionaryBinaryReader? = null

    @Volatile
    private var initialOptionalDictionaryStateLoaded: Boolean = false

    private lateinit var connectionMatrix: ConnectionMatrix.CostTable

    private lateinit var systemYomiTrie: LOUDSWithTermId
    private lateinit var systemTangoTrie: LOUDS
    private lateinit var systemTokenArray: TokenArray

    private lateinit var systemSuccinctBitVectorLBSYomi: SuccinctBitVector
    private lateinit var systemSuccinctBitVectorIsLeafYomi: SuccinctBitVector
    private lateinit var systemSuccinctBitVectorTokenArray: SuccinctBitVector
    private lateinit var systemSuccinctBitVectorTangoLBS: SuccinctBitVector

    private lateinit var singleKanjiYomiTrie: LOUDSWithTermId
    private lateinit var singleKanjiTangoTrie: LOUDS
    private lateinit var singleKanjiTokenArray: TokenArray

    private lateinit var singleKanjiSuccinctBitVectorLBSYomi: SuccinctBitVector
    private lateinit var singleKanjiSuccinctBitVectorIsLeafYomi: SuccinctBitVector
    private lateinit var singleKanjiSuccinctBitVectorTokenArray: SuccinctBitVector
    private lateinit var singleKanjiSuccinctBitVectorTangoLBS: SuccinctBitVector

    private lateinit var emojiYomiTrie: LOUDSWithTermId
    private lateinit var emojiTangoTrie: LOUDS
    private lateinit var emojiTokenArray: TokenArray

    private lateinit var emojiSuccinctBitVectorLBSYomi: SuccinctBitVector
    private lateinit var emojiSuccinctBitVectorIsLeafYomi: SuccinctBitVector
    private lateinit var emojiSuccinctBitVectorTokenArray: SuccinctBitVector
    private lateinit var emojiSuccinctBitVectorTangoLBS: SuccinctBitVector

    private lateinit var emoticonYomiTrie: LOUDSWithTermId
    private lateinit var emoticonTangoTrie: LOUDS
    private lateinit var emoticonTokenArray: TokenArray

    private lateinit var emoticonSuccinctBitVectorLBSYomi: SuccinctBitVector
    private lateinit var emoticonSuccinctBitVectorIsLeafYomi: SuccinctBitVector
    private lateinit var emoticonSuccinctBitVectorTokenArray: SuccinctBitVector
    private lateinit var emoticonSuccinctBitVectorTangoLBS: SuccinctBitVector

    private lateinit var symbolYomiTrie: LOUDSWithTermId
    private lateinit var symbolTangoTrie: LOUDS
    private lateinit var symbolTokenArray: TokenArray

    private lateinit var symbolSuccinctBitVectorLBSYomi: SuccinctBitVector
    private lateinit var symbolSuccinctBitVectorIsLeafYomi: SuccinctBitVector
    private lateinit var symbolSuccinctBitVectorTokenArray: SuccinctBitVector
    private lateinit var symbolSuccinctBitVectorTangoLBS: SuccinctBitVector

    private lateinit var readingCorrectionYomiTrie: LOUDSWithTermId
    private lateinit var readingCorrectionTangoTrie: LOUDS
    private lateinit var readingCorrectionTokenArray: TokenArray

    private lateinit var readingCorrectionSuccinctBitVectorLBSYomi: SuccinctBitVector
    private lateinit var readingCorrectionSuccinctBitVectorIsLeafYomi: SuccinctBitVector
    private lateinit var readingCorrectionSuccinctBitVectorTokenArray: SuccinctBitVector
    private lateinit var readingCorrectionSuccinctBitVectorTangoLBS: SuccinctBitVector

    @Volatile
    private var readingCorrectionDictionaryEnabled: Boolean = true


    @Volatile

    private var sudachiYomiTrie: LOUDSWithTermId? = null
    private var sudachiTangoTrie: LOUDS? = null
    private var sudachiTokenArray: TokenArray? = null

    private var sudachiSuccinctBitVectorLBSYomi: SuccinctBitVector? = null
    private var sudachiSuccinctBitVectorIsLeaf: SuccinctBitVector? = null
    private var sudachiSuccinctBitVectorTokenArray: SuccinctBitVector? = null
    private var sudachiSuccinctBitVectorLBSTango: SuccinctBitVector? = null

    private var neologdYomiTrie: LOUDSWithTermId? = null
    private var neologdTangoTrie: LOUDS? = null
    private var neologdTokenArray: TokenArray? = null

    private var neologdSuccinctBitVectorLBSYomi: SuccinctBitVector? = null
    private var neologdSuccinctBitVectorIsLeaf: SuccinctBitVector? = null
    private var neologdSuccinctBitVectorTokenArray: SuccinctBitVector? = null
    private var neologdSuccinctBitVectorLBSTango: SuccinctBitVector? = null

    private lateinit var englishEngine: EnglishEngine
    private var mozcSegmenter: MozcSegmenter? = null
    private var mozcNodeAttributeTable: MozcNodeAttributeTable? = null

    @Volatile
    private var mozcDictionaryActive: Boolean = false

    private fun isMozcParityEnabled(): Boolean =
        mozcDictionaryActive && mozcSegmenter != null && mozcNodeAttributeTable != null

    private fun graphNodeDedupModeForCurrentDictionary(): GraphNodeDedupMode =
        if (isMozcParityEnabled()) {
            GraphNodeDedupMode.MOZC_KEEP_ALL
        } else {
            GraphNodeDedupMode.EXISTING_BY_TANGO_L_R
        }

    private fun mozcNodeAttributeTableForCurrentDictionary(): MozcNodeAttributeTable? =
        if (isMozcParityEnabled()) mozcNodeAttributeTable else null

    fun setDictionaryBinaryReader(reader: DictionaryBinaryReader) {
        dictionaryBinaryReader = reader
    }

    private fun dictionaryReader(context: Context): DictionaryBinaryReader {
        dictionaryBinaryReader?.let { return it }
        val appContext = context.applicationContext
        val store = DictionaryOverrideStore(appContext, DictionaryOverrideValidator())
        return DictionaryBinaryReader(DictionarySourceResolver(appContext, store), store)
    }

    private val loadableOptionalStates = setOf(
        DictionaryCategoryLoadState.Bundled,
        DictionaryCategoryLoadState.User,
    )

    private data class TripleDictionaryData(
        val tangoTrie: LOUDS,
        val yomiTrie: LOUDSWithTermId,
        val tokenArray: TokenArray,
        val succinctBitVectorLBSYomi: SuccinctBitVector,
        val succinctBitVectorIsLeafYomi: SuccinctBitVector,
        val succinctBitVectorTokenArray: SuccinctBitVector,
        val succinctBitVectorTangoLBS: SuccinctBitVector,
    )

    private data class ConnectionMatrixSnapshot(
        val costTable: ConnectionMatrix.CostTable,
    )

    private fun connectionMatrixSnapshot(): ConnectionMatrixSnapshot = synchronized(this) {
        check(::connectionMatrix.isInitialized) {
            "connectionMatrix must be initialized from connectionId.dat before use"
        }
        ConnectionMatrixSnapshot(
            costTable = connectionMatrix,
        )
    }

    fun convertWithTrace(input: String): ConversionTrace = runBlocking {
        val graphNodeTrace = mutableListOf<GraphNodeTrace>()
        val penaltyTrace = mutableListOf<PenaltyTrace>()
        val forwardDpTrace = mutableListOf<ForwardDpTrace>()
        val boundaryTrace = mutableListOf<BoundaryTrace>()
        val candidateTrace = mutableListOf<CandidateTrace>()

        val graph = graphBuilder.constructGraph(
            input,
            systemYomiTrie,
            systemTangoTrie,
            systemTokenArray,
            succinctBitVectorLBSYomi = systemSuccinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = systemSuccinctBitVectorIsLeafYomi,
            succinctBitVectorTokenArray = systemSuccinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = systemSuccinctBitVectorTangoLBS,
            userDictionaryRepository = null,
            learnRepository = null,
            sudachiYomiTrie = sudachiYomiTrie,
            sudachiTangoTrie = sudachiTangoTrie,
            sudachiTokenArray = sudachiTokenArray,
            succinctBitVectorLBSSudachiYomi = sudachiSuccinctBitVectorLBSYomi,
            succinctBitVectorSudachiTangoLBS = sudachiSuccinctBitVectorLBSTango,
            succinctBitVectorSudachiTokenArray = sudachiSuccinctBitVectorTokenArray,
            succinctBitVectorIsLeafSudachiYomi = sudachiSuccinctBitVectorIsLeaf,
            neologdYomiTrie = neologdYomiTrie,
            neologdTangoTrie = neologdTangoTrie,
            neologdTokenArray = neologdTokenArray,
            succinctBitVectorLBSneologdYomi = neologdSuccinctBitVectorLBSYomi,
            succinctBitVectorneologdTangoLBS = neologdSuccinctBitVectorLBSTango,
            succinctBitVectorneologdTokenArray = neologdSuccinctBitVectorTokenArray,
            succinctBitVectorIsLeafneologdYomi = neologdSuccinctBitVectorIsLeaf,
            enableTypoCorrectionJapaneseFlick = false,
            typoCorrectionOffsetScore = 0,
            graphNodeDedupMode = graphNodeDedupModeForCurrentDictionary(),
            mozcNodeAttributeTable = mozcNodeAttributeTableForCurrentDictionary(),
            graphNodeTrace = graphNodeTrace,
        )

        if (graph.isNotEmpty()) {
            val connectionMatrix = connectionMatrixSnapshot()
            findPath.backwardAStarWithBunsetsu(
                graph = graph,
                length = input.length,
                connectionMatrix = connectionMatrix.costTable,
                n = 1000,
                penaltyTrace = penaltyTrace,
                forwardDpTrace = forwardDpTrace,
                boundaryTrace = boundaryTrace,
                candidateTrace = candidateTrace,
            )
        }

        ConversionTrace(
            input = input,
            graphNodes = graphNodeTrace,
            penaltyEvents = penaltyTrace,
            forwardDpEvents = forwardDpTrace,
            boundaryEvents = boundaryTrace,
            finalCandidates = candidateTrace,
        )
    }

    fun applyDictionaryOverrideState(context: Context) {
        val reader = dictionaryReader(context)
        val appContext = context.applicationContext
        val store = DictionaryOverrideStore(appContext, DictionaryOverrideValidator())
        DictionaryCompatibilityValidator(
            DictionarySourceResolver(
                appContext,
                store
            )
        ).requireActiveStateCompatible()
        val newConnectionMatrix = reader.loadConnectionMatrix(DictionaryFileKey.CONNECTION_ID)
        val newSystem = loadTripleDictionary(reader, DictionaryCategory.SYSTEM)
        val newSingleKanji = loadTripleDictionary(reader, DictionaryCategory.SINGLE_KANJI)
        val newEmoji = loadTripleDictionary(reader, DictionaryCategory.EMOJI)
        val newEmoticon = loadTripleDictionary(reader, DictionaryCategory.EMOTICON)
        val newSymbol = loadTripleDictionary(reader, DictionaryCategory.SYMBOL)

        val readingCorrectionState =
            reader.resolveCategoryLoadState(DictionaryCategory.READING_CORRECTION)
        val newReadingCorrection = if (readingCorrectionState in loadableOptionalStates) {
            loadTripleDictionary(reader, DictionaryCategory.READING_CORRECTION)
        } else {
            null
        }

        val newSudachi = loadTripleDictionary(reader, DictionaryCategory.SUDACHI)
        val newNeologd = loadTripleDictionary(reader, DictionaryCategory.NEOLOGD)
        val newMozcDictionaryActive =
            reader.resolveCategoryLoadState(DictionaryCategory.SYSTEM) == DictionaryCategoryLoadState.Bundled

        synchronized(this) {
            connectionMatrix = newConnectionMatrix
            assignSystemDictionary(newSystem)
            assignSingleKanjiDictionary(newSingleKanji)
            assignEmojiDictionary(newEmoji)
            assignEmoticonDictionary(newEmoticon)
            assignSymbolDictionary(newSymbol)

            if (newReadingCorrection != null) {
                assignReadingCorrectionDictionary(newReadingCorrection)
                readingCorrectionDictionaryEnabled = true
            } else {
                readingCorrectionDictionaryEnabled = false
            }

            assignSudachiDictionary(newSudachi)
            assignNeologdDictionary(newNeologd)
            mozcDictionaryActive = newMozcDictionaryActive
            initialOptionalDictionaryStateLoaded = true
        }
    }

    /**
     * Completes the dictionary state that is not supplied by the Hilt graph without rebuilding
     * the already-loaded core dictionaries. The IME starts this once in the background instead
     * of racing the first input against a redundant full dictionary reload.
     */
    fun initializeOptionalDictionaryStateFromCurrentSources() {
        val reader = checkNotNull(dictionaryBinaryReader) {
            "DictionaryBinaryReader must be configured before optional dictionaries"
        }
        val newSudachi = loadTripleDictionary(reader, DictionaryCategory.SUDACHI)
        val newNeologd = loadTripleDictionary(reader, DictionaryCategory.NEOLOGD)
        synchronized(this) {
            assignSudachiDictionary(newSudachi)
            assignNeologdDictionary(newNeologd)
            initialOptionalDictionaryStateLoaded = true
        }
    }

    fun isInitialOptionalDictionaryStateLoaded(): Boolean =
        initialOptionalDictionaryStateLoaded

    /**
     * `(reading, surface)` がユーザー辞書・学習辞書以外の既存辞書
     * （システム辞書・有効な Sudachi / NEologd 拡張辞書・格子記号辞書・数詞）に
     * 単一語として存在するかを判定する。
     */
    fun isKnownDictionaryWord(reading: String, surface: String): Boolean {
        if (reading.isEmpty() || surface.isEmpty()) return false
        val system: TripleDictionaryData?
        val sudachi: TripleDictionaryData?
        val neologd: TripleDictionaryData?
        val localGraphBuilder: GraphBuilder?
        synchronized(this) {
            system = if (::systemYomiTrie.isInitialized && ::systemTangoTrie.isInitialized) {
                TripleDictionaryData(
                    tangoTrie = systemTangoTrie,
                    yomiTrie = systemYomiTrie,
                    tokenArray = systemTokenArray,
                    succinctBitVectorLBSYomi = systemSuccinctBitVectorLBSYomi,
                    succinctBitVectorIsLeafYomi = systemSuccinctBitVectorIsLeafYomi,
                    succinctBitVectorTokenArray = systemSuccinctBitVectorTokenArray,
                    succinctBitVectorTangoLBS = systemSuccinctBitVectorTangoLBS,
                )
            } else {
                null
            }
            sudachi = buildOptionalTripleSnapshot(
                tangoTrie = sudachiTangoTrie,
                yomiTrie = sudachiYomiTrie,
                tokenArray = sudachiTokenArray,
                succinctBitVectorLBSYomi = sudachiSuccinctBitVectorLBSYomi,
                succinctBitVectorIsLeafYomi = sudachiSuccinctBitVectorIsLeaf,
                succinctBitVectorTokenArray = sudachiSuccinctBitVectorTokenArray,
                succinctBitVectorTangoLBS = sudachiSuccinctBitVectorLBSTango,
            )
            neologd = buildOptionalTripleSnapshot(
                tangoTrie = neologdTangoTrie,
                yomiTrie = neologdYomiTrie,
                tokenArray = neologdTokenArray,
                succinctBitVectorLBSYomi = neologdSuccinctBitVectorLBSYomi,
                succinctBitVectorIsLeafYomi = neologdSuccinctBitVectorIsLeaf,
                succinctBitVectorTokenArray = neologdSuccinctBitVectorTokenArray,
                succinctBitVectorTangoLBS = neologdSuccinctBitVectorLBSTango,
            )
            localGraphBuilder = if (::graphBuilder.isInitialized) graphBuilder else null
        }

        if (system != null && containsExactWord(system, reading, surface)) return true
        if (sudachi != null && containsExactWord(sudachi, reading, surface)) return true
        if (neologd != null && containsExactWord(neologd, reading, surface)) return true
        if (localGraphBuilder?.containsExactWordInLatticeSymbolDictionary(reading, surface) == true) {
            return true
        }
        return GraphBuilder.containsExactNumberWord(reading, surface)
    }

    private fun buildOptionalTripleSnapshot(
        tangoTrie: LOUDS?,
        yomiTrie: LOUDSWithTermId?,
        tokenArray: TokenArray?,
        succinctBitVectorLBSYomi: SuccinctBitVector?,
        succinctBitVectorIsLeafYomi: SuccinctBitVector?,
        succinctBitVectorTokenArray: SuccinctBitVector?,
        succinctBitVectorTangoLBS: SuccinctBitVector?,
    ): TripleDictionaryData? {
        if (
            tangoTrie == null ||
            yomiTrie == null ||
            tokenArray == null ||
            succinctBitVectorLBSYomi == null ||
            succinctBitVectorIsLeafYomi == null ||
            succinctBitVectorTokenArray == null ||
            succinctBitVectorTangoLBS == null
        ) {
            return null
        }
        return TripleDictionaryData(
            tangoTrie = tangoTrie,
            yomiTrie = yomiTrie,
            tokenArray = tokenArray,
            succinctBitVectorLBSYomi = succinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = succinctBitVectorIsLeafYomi,
            succinctBitVectorTokenArray = succinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = succinctBitVectorTangoLBS,
        )
    }

    private fun containsExactWord(
        dict: TripleDictionaryData,
        reading: String,
        surface: String,
    ): Boolean = GraphBuilder.containsExactWordInDictionary(
        reading = reading,
        surface = surface,
        yomiTrie = dict.yomiTrie,
        tangoTrie = dict.tangoTrie,
        tokenArray = dict.tokenArray,
        bitVectorLbsYomi = dict.succinctBitVectorLBSYomi,
        bitVectorIsLeafYomi = dict.succinctBitVectorIsLeafYomi,
        bitVectorTokenArray = dict.succinctBitVectorTokenArray,
        bitVectorLbsTango = dict.succinctBitVectorTangoLBS,
    )

    private fun loadTripleDictionary(
        reader: DictionaryBinaryReader,
        category: DictionaryCategory,
    ): TripleDictionaryData {
        val specs = DictionaryFileSpecs.forCategory(category)
        val tangoKey = specs.first { it.role == DictionaryFileRole.TANGO }.key
        val yomiKey = specs.first { it.role == DictionaryFileRole.YOMI }.key
        val tokenKey = specs.first { it.role == DictionaryFileRole.TOKEN }.key
        val tangoTrie = reader.loadLouds(tangoKey)
        val yomiTrie = reader.loadLoudsWithTermId(yomiKey)
        val tokenArray = reader.loadTokenArray(tokenKey)
        return TripleDictionaryData(
            tangoTrie = tangoTrie,
            yomiTrie = yomiTrie,
            tokenArray = tokenArray,
            succinctBitVectorLBSYomi = reader.loadYomiLbsIndex(yomiKey, yomiTrie),
            succinctBitVectorIsLeafYomi = reader.loadYomiLeafIndex(yomiKey, yomiTrie),
            succinctBitVectorTokenArray = reader.loadTokenIndex(tokenKey, tokenArray),
            succinctBitVectorTangoLBS = reader.loadTangoLbsIndex(tangoKey, tangoTrie),
        )
    }

    fun buildEngine(
        graphBuilder: GraphBuilder,
        findPath: FindPath,
        connectionMatrix: ConnectionMatrix.CostTable,

        systemTangoTrie: LOUDS,
        systemYomiTrie: LOUDSWithTermId,
        systemTokenArray: TokenArray,
        systemSuccinctBitVectorLBSYomi: SuccinctBitVector,
        systemSuccinctBitVectorIsLeafYomi: SuccinctBitVector,
        systemSuccinctBitVectorTokenArray: SuccinctBitVector,
        systemSuccinctBitVectorTangoLBS: SuccinctBitVector,

        singleKanjiTangoTrie: LOUDS,
        singleKanjiYomiTrie: LOUDSWithTermId,
        singleKanjiTokenArray: TokenArray,
        singleKanjiSuccinctBitVectorLBSYomi: SuccinctBitVector,
        singleKanjiSuccinctBitVectorIsLeafYomi: SuccinctBitVector,
        singleKanjiSuccinctBitVectorTokenArray: SuccinctBitVector,
        singleKanjiSuccinctBitVectorTangoLBS: SuccinctBitVector,

        emojiTangoTrie: LOUDS,
        emojiYomiTrie: LOUDSWithTermId,
        emojiTokenArray: TokenArray,
        emojiSuccinctBitVectorLBSYomi: SuccinctBitVector,
        emojiSuccinctBitVectorIsLeafYomi: SuccinctBitVector,
        emojiSuccinctBitVectorTokenArray: SuccinctBitVector,
        emojiSuccinctBitVectorTangoLBS: SuccinctBitVector,

        emoticonTangoTrie: LOUDS,
        emoticonYomiTrie: LOUDSWithTermId,
        emoticonTokenArray: TokenArray,
        emoticonSuccinctBitVectorLBSYomi: SuccinctBitVector,
        emoticonSuccinctBitVectorIsLeafYomi: SuccinctBitVector,
        emoticonSuccinctBitVectorTokenArray: SuccinctBitVector,
        emoticonSuccinctBitVectorTangoLBS: SuccinctBitVector,

        symbolTangoTrie: LOUDS,
        symbolYomiTrie: LOUDSWithTermId,
        symbolTokenArray: TokenArray,
        symbolSuccinctBitVectorLBSYomi: SuccinctBitVector,
        symbolSuccinctBitVectorIsLeafYomi: SuccinctBitVector,
        symbolSuccinctBitVectorTokenArray: SuccinctBitVector,
        symbolSuccinctBitVectorTangoLBS: SuccinctBitVector,

        latticeSymbolDictionary: LatticeSymbolDictionary,

        readingCorrectionTangoTrie: LOUDS,
        readingCorrectionYomiTrie: LOUDSWithTermId,
        readingCorrectionTokenArray: TokenArray,
        readingCorrectionSuccinctBitVectorLBSYomi: SuccinctBitVector,
        readingCorrectionSuccinctBitVectorIsLeafYomi: SuccinctBitVector,
        readingCorrectionSuccinctBitVectorTokenArray: SuccinctBitVector,
        readingCorrectionSuccinctBitVectorTangoLBS: SuccinctBitVector,

        engineEngine: EnglishEngine,
        mozcSegmenter: MozcSegmenter? = null,
        mozcNodeAttributeTable: MozcNodeAttributeTable? = null,
        mozcDictionaryActive: Boolean = false,
    ) {
        this@KanaKanjiEngine.graphBuilder = graphBuilder
        this@KanaKanjiEngine.findPath = findPath
        this@KanaKanjiEngine.mozcSegmenter = mozcSegmenter
        this@KanaKanjiEngine.mozcNodeAttributeTable = mozcNodeAttributeTable
        this@KanaKanjiEngine.mozcDictionaryActive = mozcDictionaryActive
        this@KanaKanjiEngine.findPath.configureMozcParityProviders(
            mozcSegmenterProvider = {
                if (this@KanaKanjiEngine.isMozcParityEnabled()) {
                    this@KanaKanjiEngine.mozcSegmenter
                } else {
                    null
                }
            },
            mozcBoundaryModeProvider = { MozcBoundaryMode.ONLY_EDGE },
        )

        // System
        this@KanaKanjiEngine.connectionMatrix = connectionMatrix
        this@KanaKanjiEngine.systemTangoTrie = systemTangoTrie
        this@KanaKanjiEngine.systemTokenArray = systemTokenArray
        this@KanaKanjiEngine.systemYomiTrie = systemYomiTrie
        this@KanaKanjiEngine.systemSuccinctBitVectorLBSYomi = systemSuccinctBitVectorLBSYomi
        this@KanaKanjiEngine.systemSuccinctBitVectorIsLeafYomi = systemSuccinctBitVectorIsLeafYomi
        this@KanaKanjiEngine.systemSuccinctBitVectorTokenArray = systemSuccinctBitVectorTokenArray
        this@KanaKanjiEngine.systemSuccinctBitVectorTangoLBS = systemSuccinctBitVectorTangoLBS

        // Single Kanji
        this@KanaKanjiEngine.singleKanjiTangoTrie = singleKanjiTangoTrie
        this@KanaKanjiEngine.singleKanjiTokenArray = singleKanjiTokenArray
        this@KanaKanjiEngine.singleKanjiYomiTrie = singleKanjiYomiTrie
        this@KanaKanjiEngine.singleKanjiSuccinctBitVectorLBSYomi =
            singleKanjiSuccinctBitVectorLBSYomi
        this@KanaKanjiEngine.singleKanjiSuccinctBitVectorIsLeafYomi =
            singleKanjiSuccinctBitVectorIsLeafYomi
        this@KanaKanjiEngine.singleKanjiSuccinctBitVectorTokenArray =
            singleKanjiSuccinctBitVectorTokenArray
        this@KanaKanjiEngine.singleKanjiSuccinctBitVectorTangoLBS =
            singleKanjiSuccinctBitVectorTangoLBS

        // Emoji
        this@KanaKanjiEngine.emojiTangoTrie = emojiTangoTrie
        this@KanaKanjiEngine.emojiTokenArray = emojiTokenArray
        this@KanaKanjiEngine.emojiYomiTrie = emojiYomiTrie
        this@KanaKanjiEngine.emojiSuccinctBitVectorLBSYomi = emojiSuccinctBitVectorLBSYomi
        this@KanaKanjiEngine.emojiSuccinctBitVectorIsLeafYomi = emojiSuccinctBitVectorIsLeafYomi
        this@KanaKanjiEngine.emojiSuccinctBitVectorTokenArray = emojiSuccinctBitVectorTokenArray
        this@KanaKanjiEngine.emojiSuccinctBitVectorTangoLBS = emojiSuccinctBitVectorTangoLBS

        /** Emoticon **/
        this@KanaKanjiEngine.emoticonTangoTrie = emoticonTangoTrie
        this@KanaKanjiEngine.emoticonTokenArray = emoticonTokenArray
        this@KanaKanjiEngine.emoticonYomiTrie = emoticonYomiTrie
        this@KanaKanjiEngine.emoticonSuccinctBitVectorLBSYomi = emoticonSuccinctBitVectorLBSYomi
        this@KanaKanjiEngine.emoticonSuccinctBitVectorIsLeafYomi =
            emoticonSuccinctBitVectorIsLeafYomi
        this@KanaKanjiEngine.emoticonSuccinctBitVectorTokenArray =
            emoticonSuccinctBitVectorTokenArray
        this@KanaKanjiEngine.emoticonSuccinctBitVectorTangoLBS = emoticonSuccinctBitVectorTangoLBS

        /** Symbol **/
        this@KanaKanjiEngine.symbolTangoTrie = symbolTangoTrie
        this@KanaKanjiEngine.symbolTokenArray = symbolTokenArray
        this@KanaKanjiEngine.symbolYomiTrie = symbolYomiTrie
        this@KanaKanjiEngine.symbolSuccinctBitVectorLBSYomi = symbolSuccinctBitVectorLBSYomi
        this@KanaKanjiEngine.symbolSuccinctBitVectorIsLeafYomi = symbolSuccinctBitVectorIsLeafYomi
        this@KanaKanjiEngine.symbolSuccinctBitVectorTokenArray = symbolSuccinctBitVectorTokenArray
        this@KanaKanjiEngine.symbolSuccinctBitVectorTangoLBS = symbolSuccinctBitVectorTangoLBS
        // 格子の記号は候補の記号とは別の辞書 (LatticeSymbolDictionary)
        this@KanaKanjiEngine.graphBuilder.updateSymbolDictionary(
            yomiTrie = latticeSymbolDictionary.yomiTrie,
            tangoTrie = latticeSymbolDictionary.tangoTrie,
            tokenArray = latticeSymbolDictionary.tokenArray,
            succinctBitVectorLBSYomi = latticeSymbolDictionary.succinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = latticeSymbolDictionary.succinctBitVectorIsLeafYomi,
            succinctBitVectorTokenArray = latticeSymbolDictionary.succinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = latticeSymbolDictionary.succinctBitVectorTangoLBS,
        )

        /** Reading Correction **/
        this@KanaKanjiEngine.readingCorrectionTangoTrie = readingCorrectionTangoTrie
        this@KanaKanjiEngine.readingCorrectionTokenArray = readingCorrectionTokenArray
        this@KanaKanjiEngine.readingCorrectionYomiTrie = readingCorrectionYomiTrie
        this@KanaKanjiEngine.readingCorrectionSuccinctBitVectorLBSYomi =
            readingCorrectionSuccinctBitVectorLBSYomi
        this@KanaKanjiEngine.readingCorrectionSuccinctBitVectorIsLeafYomi =
            readingCorrectionSuccinctBitVectorIsLeafYomi
        this@KanaKanjiEngine.readingCorrectionSuccinctBitVectorTokenArray =
            readingCorrectionSuccinctBitVectorTokenArray
        this@KanaKanjiEngine.readingCorrectionSuccinctBitVectorTangoLBS =
            readingCorrectionSuccinctBitVectorTangoLBS

        this.englishEngine = engineEngine
    }

    private fun assignSystemDictionary(data: TripleDictionaryData) {
        systemTangoTrie = data.tangoTrie
        systemYomiTrie = data.yomiTrie
        systemTokenArray = data.tokenArray
        systemSuccinctBitVectorLBSYomi = data.succinctBitVectorLBSYomi
        systemSuccinctBitVectorIsLeafYomi = data.succinctBitVectorIsLeafYomi
        systemSuccinctBitVectorTokenArray = data.succinctBitVectorTokenArray
        systemSuccinctBitVectorTangoLBS = data.succinctBitVectorTangoLBS
    }

    private fun assignSingleKanjiDictionary(data: TripleDictionaryData) {
        singleKanjiTangoTrie = data.tangoTrie
        singleKanjiYomiTrie = data.yomiTrie
        singleKanjiTokenArray = data.tokenArray
        singleKanjiSuccinctBitVectorLBSYomi = data.succinctBitVectorLBSYomi
        singleKanjiSuccinctBitVectorIsLeafYomi = data.succinctBitVectorIsLeafYomi
        singleKanjiSuccinctBitVectorTokenArray = data.succinctBitVectorTokenArray
        singleKanjiSuccinctBitVectorTangoLBS = data.succinctBitVectorTangoLBS
    }

    private fun assignEmojiDictionary(data: TripleDictionaryData) {
        emojiTangoTrie = data.tangoTrie
        emojiYomiTrie = data.yomiTrie
        emojiTokenArray = data.tokenArray
        emojiSuccinctBitVectorLBSYomi = data.succinctBitVectorLBSYomi
        emojiSuccinctBitVectorIsLeafYomi = data.succinctBitVectorIsLeafYomi
        emojiSuccinctBitVectorTokenArray = data.succinctBitVectorTokenArray
        emojiSuccinctBitVectorTangoLBS = data.succinctBitVectorTangoLBS
    }

    private fun assignEmoticonDictionary(data: TripleDictionaryData) {
        emoticonTangoTrie = data.tangoTrie
        emoticonYomiTrie = data.yomiTrie
        emoticonTokenArray = data.tokenArray
        emoticonSuccinctBitVectorLBSYomi = data.succinctBitVectorLBSYomi
        emoticonSuccinctBitVectorIsLeafYomi = data.succinctBitVectorIsLeafYomi
        emoticonSuccinctBitVectorTokenArray = data.succinctBitVectorTokenArray
        emoticonSuccinctBitVectorTangoLBS = data.succinctBitVectorTangoLBS
    }

    private fun assignSymbolDictionary(data: TripleDictionaryData) {
        symbolTangoTrie = data.tangoTrie
        symbolYomiTrie = data.yomiTrie
        symbolTokenArray = data.tokenArray
        symbolSuccinctBitVectorLBSYomi = data.succinctBitVectorLBSYomi
        symbolSuccinctBitVectorIsLeafYomi = data.succinctBitVectorIsLeafYomi
        symbolSuccinctBitVectorTokenArray = data.succinctBitVectorTokenArray
        symbolSuccinctBitVectorTangoLBS = data.succinctBitVectorTangoLBS
    }

    private fun assignReadingCorrectionDictionary(data: TripleDictionaryData) {
        readingCorrectionTangoTrie = data.tangoTrie
        readingCorrectionYomiTrie = data.yomiTrie
        readingCorrectionTokenArray = data.tokenArray
        readingCorrectionSuccinctBitVectorLBSYomi = data.succinctBitVectorLBSYomi
        readingCorrectionSuccinctBitVectorIsLeafYomi = data.succinctBitVectorIsLeafYomi
        readingCorrectionSuccinctBitVectorTokenArray = data.succinctBitVectorTokenArray
        readingCorrectionSuccinctBitVectorTangoLBS = data.succinctBitVectorTangoLBS
    }

    private fun assignSudachiDictionary(data: TripleDictionaryData?) {
        sudachiTangoTrie = data?.tangoTrie
        sudachiYomiTrie = data?.yomiTrie
        sudachiTokenArray = data?.tokenArray
        sudachiSuccinctBitVectorLBSYomi = data?.succinctBitVectorLBSYomi
        sudachiSuccinctBitVectorIsLeaf = data?.succinctBitVectorIsLeafYomi
        sudachiSuccinctBitVectorTokenArray = data?.succinctBitVectorTokenArray
        sudachiSuccinctBitVectorLBSTango = data?.succinctBitVectorTangoLBS
    }

    private fun assignNeologdDictionary(data: TripleDictionaryData?) {
        neologdTangoTrie = data?.tangoTrie
        neologdYomiTrie = data?.yomiTrie
        neologdTokenArray = data?.tokenArray
        neologdSuccinctBitVectorLBSYomi = data?.succinctBitVectorLBSYomi
        neologdSuccinctBitVectorIsLeaf = data?.succinctBitVectorIsLeafYomi
        neologdSuccinctBitVectorTokenArray = data?.succinctBitVectorTokenArray
        neologdSuccinctBitVectorLBSTango = data?.succinctBitVectorTangoLBS
    }

    fun buildSudachiDictionary(context: Context) {
        val reader = dictionaryReader(context)
        this.sudachiTangoTrie = reader.loadLouds(DictionaryFileKey.SUDACHI_TANGO)
        this.sudachiYomiTrie = reader.loadLoudsWithTermId(DictionaryFileKey.SUDACHI_YOMI)
        this.sudachiTokenArray = reader.loadTokenArray(DictionaryFileKey.SUDACHI_TOKEN)
        this.sudachiSuccinctBitVectorLBSYomi = SuccinctBitVector(sudachiYomiTrie!!.LBS)
        this.sudachiSuccinctBitVectorIsLeaf = SuccinctBitVector(sudachiYomiTrie!!.isLeaf)
        this.sudachiSuccinctBitVectorTokenArray = SuccinctBitVector(sudachiTokenArray!!.bitvector)
        this.sudachiSuccinctBitVectorLBSTango = SuccinctBitVector(sudachiTangoTrie!!.LBS)
    }

    fun buildNeologdDictionary(context: Context) {
        val reader = dictionaryReader(context)
        this.neologdTangoTrie = reader.loadLouds(DictionaryFileKey.NEOLOGD_TANGO)
        this.neologdYomiTrie = reader.loadLoudsWithTermId(DictionaryFileKey.NEOLOGD_YOMI)
        this.neologdTokenArray = reader.loadTokenArray(DictionaryFileKey.NEOLOGD_TOKEN)
        this.neologdSuccinctBitVectorLBSYomi = SuccinctBitVector(neologdYomiTrie!!.LBS)
        this.neologdSuccinctBitVectorIsLeaf = SuccinctBitVector(neologdYomiTrie!!.isLeaf)
        this.neologdSuccinctBitVectorTokenArray = SuccinctBitVector(neologdTokenArray!!.bitvector)
        this.neologdSuccinctBitVectorLBSTango = SuccinctBitVector(neologdTangoTrie!!.LBS)
    }

    fun releaseSudachiDictionary() {
        this.sudachiTangoTrie = null
        this.sudachiYomiTrie = null
        this.sudachiTokenArray = null
        this.sudachiSuccinctBitVectorLBSYomi = null
        this.sudachiSuccinctBitVectorIsLeaf = null
        this.sudachiSuccinctBitVectorTokenArray = null
        this.sudachiSuccinctBitVectorLBSTango = null
    }

    fun releaseNeologdDictionary() {
        this.neologdTangoTrie = null
        this.neologdYomiTrie = null
        this.neologdTokenArray = null
        this.neologdSuccinctBitVectorLBSYomi = null
        this.neologdSuccinctBitVectorIsLeaf = null
        this.neologdSuccinctBitVectorTokenArray = null
        this.neologdSuccinctBitVectorLBSTango = null
    }

    fun isSudachiDictionaryInitialized(): Boolean {
        return !(this.sudachiYomiTrie == null || this.sudachiTangoTrie == null || this.sudachiTokenArray == null)
    }

    fun isNeologdDictionaryInitialized(): Boolean {
        return !(this.neologdYomiTrie == null || this.neologdTangoTrie == null || this.neologdTokenArray == null)
    }

    /**
     * 素の一発変換: [getCandidatesOriginal] と同じ格子（constructGraph + backwardAStar）だけを
     * 走らせ、後処理（数字・かな変種・絵文字/記号・英語・単漢字・読み前方一致列挙・予測・
     * 読み訂正・ことわざ）を一切行わない。格子のみの結果を比較・検証したい場合に使用する。
     */
    suspend fun getDraftCandidatesLatticeOnly(
        input: String,
        n: Int,
        userDictionaryRepository: UserDictionaryRepository?,
        learnRepository: LearnRepository?,
        beamWidth: Int = 20,
        enableTypoCorrectionJapaneseFlick: Boolean = false,
        typoCorrectionOffsetScore: Int = 3000,
    ): List<Candidate> {
        val conversionContext = currentCoroutineContext()

        val graph = constructDraftGraph(
            input = input,
            userDictionaryRepository = userDictionaryRepository,
            learnRepository = learnRepository,
            beamWidth = beamWidth,
            enableTypoCorrectionJapaneseFlick = enableTypoCorrectionJapaneseFlick,
            typoCorrectionOffsetScore = typoCorrectionOffsetScore,
        )

        val result: List<Candidate> = if (graph.isEmpty()) {
            listOf(
                Candidate(
                    string = input,
                    type = (1).toByte(),
                    length = input.length.toUByte(),
                    score = 4000
                )
            )
        } else {
            val connectionMatrix = connectionMatrixSnapshot()
            findPath.backwardAStar(
                graph = graph,
                length = input.length,
                connectionMatrix = connectionMatrix.costTable,
                n = n,
                beamWidth = beamWidth,
                cancellationCheck = { conversionContext.ensureActive() },
            )
        }
        conversionContext.ensureActive()
        return result
    }

    /** 連接コストの表 (JasmineConversion の下書きの GBDT が、[getDraftLatticeWords] の格子を素の Mozc のコストで解くのに使う)。 */
    fun connectionCostTable(): ConnectionMatrix.CostTable = connectionMatrixSnapshot().costTable

    /** 読み [input] の格子語スナップショット。[start] は読み内 0-indexed 開始位置。 */
    data class DraftLatticeWord(
        val start: Int,
        val readingLength: Int,
        val surface: String,
        val leftId: Short = 0,
        val rightId: Short = 0,
        /** Local node cost used only to break ties between complete surface/reading tilings. */
        val cost: Int = 0,
    )

    /** Jasmine 予測変換（辞書補完候補）の 1 エントリ。 */
    data class SystemCompletionHit(
        val surface: String,
        val reading: String,
        val cost: Int,
        val leftId: Short = 0,
        val rightId: Short = 0,
    )

    /**
     * 構築済みラティスから全文変換の N-best 候補を生成する差し替え口（Jasmine 変換用）。
     * null または空リストを返した場合は従来の backwardAStar へフォールバックする。
     */
    fun interface FullSentenceCandidateResolver {
        suspend fun resolve(
            words: List<DraftLatticeWord>,
            connectionCostTable: ConnectionMatrix.CostTable,
            nBest: Int,
        ): List<Candidate>?
    }

    private fun extractDraftLatticeWords(
        graph: Map<Int, MutableList<Node>>,
        inputLength: Int,
    ): List<DraftLatticeWord> = graph.entries
        .asSequence()
        .filter { it.key in 1..inputLength }
        .flatMap { entry -> entry.value.asSequence() }
        .filter { it.tango != "BOS" && it.tango != "EOS" }
        .map {
            DraftLatticeWord(
                start = it.sPos,
                readingLength = it.len.toInt(),
                surface = it.tango,
                leftId = it.l,
                rightId = it.r,
                cost = it.adjustedScore,
            )
        }
        .toList()

    private suspend fun resolveFullSentenceNBest(
        input: String,
        graph: MutableMap<Int, MutableList<Node>>,
        n: Int,
        beamWidth: Int,
        conversionContext: kotlin.coroutines.CoroutineContext,
        fullSentenceResolver: FullSentenceCandidateResolver?,
    ): List<Candidate> {
        if (graph.isEmpty()) {
            return listOf(
                Candidate(
                    string = input,
                    type = (1).toByte(),
                    length = input.length.toUByte(),
                    score = 4000,
                )
            )
        }
        val connectionMatrix = connectionMatrixSnapshot()
        if (fullSentenceResolver != null) {
            val resolved = fullSentenceResolver.resolve(
                words = extractDraftLatticeWords(graph, input.length),
                connectionCostTable = connectionMatrix.costTable,
                nBest = n,
            )
            if (!resolved.isNullOrEmpty()) {
                return resolved
            }
        }
        return findPath.backwardAStar(
            graph = graph,
            length = input.length,
            connectionMatrix = connectionMatrix.costTable,
            n = n,
            beamWidth = beamWidth,
            cancellationCheck = { conversionContext.ensureActive() },
        )
    }

    /**
     * 読み全体の辞書語一覧（構築直後の未刈り込み格子）。Jasmine 変換の格子と、
     * 誤変換・同音語の監査テストが使う。
     * [includeBeamPruned] のときは同じ格子に forward DP（backwardAStar n=1）を掛けた後の
     * 生き残りも返す（ビーム刈り込みの損失計測用）。
     */
    suspend fun getDraftLatticeWords(
        input: String,
        userDictionaryRepository: UserDictionaryRepository?,
        learnRepository: LearnRepository?,
        beamWidth: Int = 20,
        includeBeamPruned: Boolean = false,
    ): Pair<List<DraftLatticeWord>, List<DraftLatticeWord>?> {
        val conversionContext = currentCoroutineContext()
        val graph = constructDraftGraph(
            input = input,
            userDictionaryRepository = userDictionaryRepository,
            learnRepository = learnRepository,
            beamWidth = beamWidth,
        )
        if (graph.isEmpty()) return Pair(emptyList(), if (includeBeamPruned) emptyList() else null)

        val full = extractDraftLatticeWords(graph, input.length)
        var pruned: List<DraftLatticeWord>? = null
        if (includeBeamPruned) {
            val connectionMatrix = connectionMatrixSnapshot()
            // forwardDp は graph を位置ごと上位 beamWidth ノードへ破壊的に切り詰める。
            findPath.backwardAStar(
                graph = graph,
                length = input.length,
                connectionMatrix = connectionMatrix.costTable,
                n = 1,
                beamWidth = beamWidth,
                cancellationCheck = { conversionContext.ensureActive() },
            )
            pruned = extractDraftLatticeWords(graph, input.length)
        }
        conversionContext.ensureActive()
        return Pair(full, pruned)
    }

    private suspend fun constructDraftGraph(
        input: String,
        userDictionaryRepository: UserDictionaryRepository?,
        learnRepository: LearnRepository?,
        beamWidth: Int,
        enableTypoCorrectionJapaneseFlick: Boolean = false,
        typoCorrectionOffsetScore: Int = 3000,
    ): MutableMap<Int, MutableList<Node>> {
        return graphBuilder.constructGraph(
            input,
            systemYomiTrie,
            systemTangoTrie,
            systemTokenArray,
            succinctBitVectorLBSYomi = systemSuccinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = systemSuccinctBitVectorIsLeafYomi,
            succinctBitVectorTokenArray = systemSuccinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = systemSuccinctBitVectorTangoLBS,
            userDictionaryRepository = userDictionaryRepository,
            learnRepository = learnRepository,
            sudachiYomiTrie = sudachiYomiTrie,
            sudachiTangoTrie = sudachiTangoTrie,
            sudachiTokenArray = sudachiTokenArray,
            succinctBitVectorLBSSudachiYomi = sudachiSuccinctBitVectorLBSYomi,
            succinctBitVectorSudachiTangoLBS = sudachiSuccinctBitVectorLBSTango,
            succinctBitVectorSudachiTokenArray = sudachiSuccinctBitVectorTokenArray,
            succinctBitVectorIsLeafSudachiYomi = sudachiSuccinctBitVectorIsLeaf,
            neologdYomiTrie = neologdYomiTrie,
            neologdTangoTrie = neologdTangoTrie,
            neologdTokenArray = neologdTokenArray,
            succinctBitVectorLBSneologdYomi = neologdSuccinctBitVectorLBSYomi,
            succinctBitVectorneologdTangoLBS = neologdSuccinctBitVectorLBSTango,
            succinctBitVectorneologdTokenArray = neologdSuccinctBitVectorTokenArray,
            succinctBitVectorIsLeafneologdYomi = neologdSuccinctBitVectorIsLeaf,
            enableTypoCorrectionJapaneseFlick = enableTypoCorrectionJapaneseFlick,
            typoCorrectionOffsetScore = typoCorrectionOffsetScore,
            graphNodeDedupMode = graphNodeDedupModeForCurrentDictionary(),
            mozcNodeAttributeTable = mozcNodeAttributeTableForCurrentDictionary(),
            beamWidth = beamWidth,
        )
    }

    suspend fun getCandidatesOriginal(
        input: String,
        n: Int,
        userDictionaryRepository: UserDictionaryRepository?,
        learnRepository: LearnRepository?,
        enableTypoCorrectionJapaneseFlick: Boolean = false,
        enableTypoCorrectionQwertyEnglish: Boolean = false,
        typoCorrectionOffsetScore: Int,
        beamWidth: Int = 20,
        predictionConfig: PredictionConfig = PredictionConfig(),
        fullSentenceResolver: FullSentenceCandidateResolver? = null,
    ): List<Candidate> {
        val conversionContext = currentCoroutineContext()

        val graph = graphBuilder.constructGraph(
            input,
            systemYomiTrie,
            systemTangoTrie,
            systemTokenArray,
            succinctBitVectorLBSYomi = systemSuccinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = systemSuccinctBitVectorIsLeafYomi,
            succinctBitVectorTokenArray = systemSuccinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = systemSuccinctBitVectorTangoLBS,
            userDictionaryRepository = userDictionaryRepository,
            learnRepository = if (fullSentenceResolver != null) null else learnRepository,
            sudachiYomiTrie = sudachiYomiTrie,
            sudachiTangoTrie = sudachiTangoTrie,
            sudachiTokenArray = sudachiTokenArray,
            succinctBitVectorLBSSudachiYomi = sudachiSuccinctBitVectorLBSYomi,
            succinctBitVectorSudachiTangoLBS = sudachiSuccinctBitVectorLBSTango,
            succinctBitVectorSudachiTokenArray = sudachiSuccinctBitVectorTokenArray,
            succinctBitVectorIsLeafSudachiYomi = sudachiSuccinctBitVectorIsLeaf,
            neologdYomiTrie = neologdYomiTrie,
            neologdTangoTrie = neologdTangoTrie,
            neologdTokenArray = neologdTokenArray,
            succinctBitVectorLBSneologdYomi = neologdSuccinctBitVectorLBSYomi,
            succinctBitVectorneologdTangoLBS = neologdSuccinctBitVectorLBSTango,
            succinctBitVectorneologdTokenArray = neologdSuccinctBitVectorTokenArray,
            succinctBitVectorIsLeafneologdYomi = neologdSuccinctBitVectorIsLeaf,
            enableTypoCorrectionJapaneseFlick = enableTypoCorrectionJapaneseFlick,
            typoCorrectionOffsetScore = typoCorrectionOffsetScore,
            graphNodeDedupMode = graphNodeDedupModeForCurrentDictionary(),
            mozcNodeAttributeTable = mozcNodeAttributeTableForCurrentDictionary(),
            beamWidth = beamWidth,
        )

        val resultNBestFinalDeferred: List<Candidate> = resolveFullSentenceNBest(
            input = input,
            graph = graph,
            n = n,
            beamWidth = beamWidth,
            conversionContext = conversionContext,
            fullSentenceResolver = fullSentenceResolver,
        )
        conversionContext.ensureActive()

        if (input.isDigitsOnly()) {
            // 1. Generate full-width, time, and date candidates as before.
            val fullWidth = Candidate(
                string = input.toFullWidthDigitsEfficient(),
                type = 22,
                length = input.length.toUByte(),
                score = 8000,
                leftId = 2040,
                rightId = 2040
            )
            val halfWidth = Candidate(
                string = input.convertFullWidthToHalfWidth(),
                type = 31,
                length = input.length.toUByte(),
                score = 8000,
                leftId = 2040,
                rightId = 2040
            )
            val timeConversion = createCandidatesForTime(input)
            val dateConversion = createCandidatesForDateInDigit(input)

            // 2. Correctly generate number-to-Kanji/comma candidates.
            val numberValue = input.toLongOrNull() // Safely convert the digit string to a number.
            val numberCandidates = if (numberValue != null) {
                buildList {
                    // Full Kanji style (e.g., 百二十三)
                    add(
                        Candidate(
                            string = numberValue.toKanji(),
                            type = 17, // Using 17 for Kanji
                            score = 2000,
                            length = input.length.toUByte(),
                            leftId = 2040,
                            rightId = 2040
                        )
                    )
                    // Comma-separated style (e.g., 1,234)
                    add(
                        Candidate(
                            string = input.addCommasToNumber(),
                            type = 19,
                            score = 8001,
                            length = input.length.toUByte(),
                            leftId = 2040,
                            rightId = 2040
                        )
                    )
                    // Original number string itself (e.g., 123)
                    add(
                        Candidate(
                            string = input,
                            type = 18,
                            score = 8002,
                            length = input.length.toUByte(),
                            leftId = 2040,
                            rightId = 2040
                        )
                    )
                    // Mixed Kanji style (e.g., 12万3456)
                    add(
                        Candidate(
                            string = numberValue.convertToKanjiNotation(),
                            type = 23, // Using a different type for this style
                            score = 7900, // Lower score for the mixed style
                            length = input.length.toUByte(),
                            leftId = 2040,
                            rightId = 2040
                        )
                    )
                }
            } else {
                emptyList()
            }

            val superscriptCandidate = Candidate(
                string = input.toSuperscriptDigits(),
                type = 21,
                score = 8000,
                length = input.length.toUByte(),
                leftId = 2040,
                rightId = 2040
            )

            val subscriptCandidate = Candidate(
                string = input.toSubscriptDigits(),
                type = 20,
                score = 8001,
                length = input.length.toUByte(),
                leftId = 2040,
                rightId = 2040
            )

            val valueBasedCandidates = if (predictionConfig.showSymbolCandidates && numberValue != null) {
                createValueBasedSymbolCandidates(numberValue, input.length.toUByte())
            } else {
                emptyList()
            }

            // 3. Combine and return all generated candidates.
            return resultNBestFinalDeferred + timeConversion + dateConversion + fullWidth + halfWidth + numberCandidates + superscriptCandidate + subscriptCandidate + valueBasedCandidates
        }

        if (input.containsDigit() && input.containsFullWidthNumber()) {
            val resultWithHankaku = addHalfWidthCandidates(resultNBestFinalDeferred)
            val finalList = resultWithHankaku.sortedBy { it.score }
            // 3. Combine and return all generated candidates.
            return finalList
        }

        val hirakanaAndKana = listOf(
            Candidate(input, 3, input.length.toUByte(), 6000),
            Candidate(input.hiraToKata(), 4, input.length.toUByte(), 6000),
            Candidate(input.toHankakuKatakana(), 31, input.length.toUByte(), 6000)
        )

        val emojiCommonPrefixDeferred = deferredPredictionEmojiSymbols(
            input = input,
            yomiTrie = emojiYomiTrie,
            succinctBitVector = emojiSuccinctBitVectorLBSYomi,
            predictionConfig = predictionConfig,
            enabled = predictionConfig.showEmojiCandidates,
        )

        val symbolCommonPrefixDeferred = deferredPredictionEmojiSymbols(
            input = input,
            yomiTrie = symbolYomiTrie,
            succinctBitVector = symbolSuccinctBitVectorLBSYomi,
            predictionConfig = predictionConfig,
            enabled = predictionConfig.showSymbolCandidates,
        )

        val emojiListDeferred = deferredFromDictionarySymbols(
            input = input,
            commonPrefixListString = emojiCommonPrefixDeferred,
            yomiTrie = emojiYomiTrie,
            tokenArray = emojiTokenArray,
            tangoTrie = emojiTangoTrie,
            succinctBitVectorLBSYomi = emojiSuccinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = emojiSuccinctBitVectorIsLeafYomi,
            succinctBitVectorTokenArray = emojiSuccinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = emojiSuccinctBitVectorTangoLBS,
            type = 11,
            predictionConfig = predictionConfig,
        )

        val symbolListDeferred = deferredFromDictionarySymbols(
            input = input,
            commonPrefixListString = symbolCommonPrefixDeferred,
            yomiTrie = symbolYomiTrie,
            tokenArray = symbolTokenArray,
            tangoTrie = symbolTangoTrie,
            succinctBitVectorLBSYomi = symbolSuccinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = symbolSuccinctBitVectorIsLeafYomi,
            succinctBitVectorTokenArray = symbolSuccinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = symbolSuccinctBitVectorTangoLBS,
            type = 13,
            predictionConfig = predictionConfig,
        )

        Timber.d("Candidate Symbols: ${symbolListDeferred.map { it.string }}")

        val singleKanjiListDeferred = deferredFromDictionarySingleKanji(
            input = input,
            yomiTrie = singleKanjiYomiTrie,
            tokenArray = singleKanjiTokenArray,
            tangoTrie = singleKanjiTangoTrie,
            succinctBitVectorLBSYomi = singleKanjiSuccinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = singleKanjiSuccinctBitVectorIsLeafYomi,
            succinctBitVectorTokenArray = singleKanjiSuccinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = singleKanjiSuccinctBitVectorTangoLBS,
            type = 7
        )

        val symbolCommonPrefixDeferredHalfWidth =
            if (predictionConfig.showSymbolCandidates && input.all { !it.isLetterOrDigit() && !it.isWhitespace() }) listOf(input.convertFullWidthToHalfWidth())
            else emptyList()

        val symbolHalfWidthListDeferred =
            if (symbolCommonPrefixDeferredHalfWidth.isEmpty()) emptyList() else deferredFromDictionary(
                commonPrefixListString = symbolCommonPrefixDeferredHalfWidth,
                yomiTrie = symbolYomiTrie,
                tokenArray = symbolTokenArray,
                tangoTrie = symbolTangoTrie,
                succinctBitVectorLBSYomi = symbolSuccinctBitVectorLBSYomi,
                succinctBitVectorIsLeafYomi = symbolSuccinctBitVectorIsLeafYomi,
                succinctBitVectorTokenArray = symbolSuccinctBitVectorTokenArray,
                succinctBitVectorTangoLBS = symbolSuccinctBitVectorTangoLBS,
                type = 21
            )

        val englishDeferred = if (input.isAllEnglishLetters()) {
            getEnglishCandidates(
                input = input,
                enableTypoCorrection = enableTypoCorrectionQwertyEnglish,
                enablePrediction = predictionConfig.englishPredictionEnabled,
            )
        } else if (input.isAllFullWidthAscii()) {
            getEnglishCandidates(
                input = input.toHankakuAlphabet(),
                enableTypoCorrection = enableTypoCorrectionQwertyEnglish,
                enablePrediction = predictionConfig.englishPredictionEnabled,
            )
        } else {
            emptyList()
        }

        val englishZenkaku = if (input.isAllHalfWidthAscii()) {
            val fullWidthInput = input.toFullWidth()
            listOf(
                Candidate(
                    string = fullWidthInput.lowercase(),
                    type = (30).toByte(),
                    length = input.length.toUByte(),
                    score = 30000
                ), Candidate(
                    string = fullWidthInput.uppercase(),
                    type = (30).toByte(),
                    length = input.length.toUByte(),
                    score = 30000
                )
            )
        } else {
            emptyList()
        }

        if (input.length == 1) return resultNBestFinalDeferred.sortedBy { it.score } + (englishDeferred + englishZenkaku).sortedBy { it.score } + hirakanaAndKana + emojiListDeferred + symbolListDeferred + symbolHalfWidthListDeferred + singleKanjiListDeferred

        val yomiPartOfDeferred = if (input.length > 16) {
            emptyList()
        } else {
            systemYomiTrie.commonPrefixSearch(
                str = input, succinctBitVector = systemSuccinctBitVectorLBSYomi
            ).asReversed()
        }

        val readingCorrectionCommonPrefixDeferred = if (readingCorrectionDictionaryEnabled && predictionConfig.japanesePredictionEnabled && predictionConfig.readingCorrectionEnabled) {
            deferredPrediction(
                input = input,
                yomiTrie = readingCorrectionYomiTrie,
                succinctBitVector = readingCorrectionSuccinctBitVectorLBSYomi,
                predictionConfig = predictionConfig,
            )
        } else {
            emptyList()
        }

        val predictiveSearchResult: List<Candidate> =
            buildSystemPredictiveCandidates(input, predictionConfig)

        val yomiPartListDeferred: List<Candidate> = yomiPartOfDeferred.flatMap { yomi ->
            val termId = systemYomiTrie.getTermId(
                systemYomiTrie.getNodeIndex(
                    yomi,
                    systemSuccinctBitVectorLBSYomi,
                ), systemSuccinctBitVectorIsLeafYomi
            )
            systemTokenArray.getListDictionaryByYomiTermId(
                termId, succinctBitVector = systemSuccinctBitVectorTokenArray
            ).map {
                Candidate(
                    string = when (it.nodeId) {
                        -2 -> yomi
                        -1 -> yomi.hiraToKata()
                        else -> systemTangoTrie.getLetter(
                            it.nodeId, systemSuccinctBitVectorTangoLBS
                        )
                    },
                    type = if (yomi.length == input.length) 2 else 5,
                    length = yomi.length.toUByte(),
                    score = it.wordCost.toInt(),
                    leftId = systemTokenArray.leftIds[it.posTableIndex.toInt()],
                    rightId = systemTokenArray.rightIds[it.posTableIndex.toInt()]
                )
            }
        }

        val readingCorrectionListDeferred: List<Candidate> =
            readingCorrectionCommonPrefixDeferred.flatMap { yomi ->
                val termId = readingCorrectionYomiTrie.getTermIdShortArray(
                    readingCorrectionYomiTrie.getNodeIndex(
                        yomi, readingCorrectionSuccinctBitVectorLBSYomi
                    ), readingCorrectionSuccinctBitVectorIsLeafYomi
                )
                readingCorrectionTokenArray.getListDictionaryByYomiTermIdShortArray(
                    termId, readingCorrectionSuccinctBitVectorTokenArray
                ).map {
                    Candidate(
                        string = when (it.nodeId) {
                            -2 -> yomi
                            -1 -> yomi.hiraToKata()
                            else -> readingCorrectionTangoTrie.getLetterShortArray(
                                it.nodeId, readingCorrectionSuccinctBitVectorTangoLBS
                            )
                        },
                        type = 15,
                        length = yomi.length.toUByte(),
                        score = if (yomi.length == input.length) {
                            it.wordCost.toInt() + 4000
                        } else {
                            it.wordCost.toInt() + predictionConfig.completionPenalty(
                                input.length,
                                yomi.length,
                                penaltyPerCharacter = 8_000,
                                longInputFlatPenalty = null,
                            )
                        },
                        leftId = readingCorrectionTokenArray.leftIds[it.posTableIndex.toInt()],
                        rightId = readingCorrectionTokenArray.rightIds[it.posTableIndex.toInt()]
                    )
                }
            }

        val listOfDictionaryToday: List<Candidate> = createTemporalDictionaryCandidates(input)

        val convertYearToEra: List<Candidate> = when {
            input.matches(Regex("""\d{1,4}ねん""")) -> {
                val year = input.removeSuffix("ねん").toIntOrNull()
                if (year != null) createCandidatesForEra(year, input) else emptyList()
            }

            else -> emptyList()
        }

        val numbersDeferred = generateNumberCandidates(
            input = input,
            showSymbolCandidates = predictionConfig.showSymbolCandidates,
        )

        val cleanSudachiList = getCleanSudachi(input, predictionConfig)
        val neologdList = getNeologd(input, predictionConfig)

        val resultList =
            resultNBestFinalDeferred + readingCorrectionListDeferred + predictiveSearchResult + cleanSudachiList + neologdList + listOfDictionaryToday + numbersDeferred + convertYearToEra

        val resultListFinal =
            resultList.sortedWith(compareBy<Candidate> { it.score }.thenBy { it.string })

        return resultListFinal + symbolHalfWidthListDeferred + (englishDeferred + englishZenkaku).sortedBy { it.score } + emojiListDeferred.sortedBy { it.score } + symbolListDeferred + hirakanaAndKana + yomiPartListDeferred + singleKanjiListDeferred

    }

    suspend fun getCandidates(
        input: String,
        n: Int,
        userDictionaryRepository: UserDictionaryRepository?,
        learnRepository: LearnRepository?,
        enableTypoCorrectionJapaneseFlick: Boolean = false,
        enableTypoCorrectionQwertyEnglish: Boolean = false,
        typoCorrectionOffsetScore: Int,
        beamWidth: Int = 20,
        predictionConfig: PredictionConfig = PredictionConfig(),
        fullSentenceResolver: FullSentenceCandidateResolver? = null,
    ): List<Candidate> {
        val conversionContext = currentCoroutineContext()

        val graph = graphBuilder.constructGraph(
            input,
            systemYomiTrie,
            systemTangoTrie,
            systemTokenArray,
            succinctBitVectorLBSYomi = systemSuccinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = systemSuccinctBitVectorIsLeafYomi,
            succinctBitVectorTokenArray = systemSuccinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = systemSuccinctBitVectorTangoLBS,
            userDictionaryRepository = userDictionaryRepository,
            learnRepository = if (fullSentenceResolver != null) null else learnRepository,
            sudachiYomiTrie = sudachiYomiTrie,
            sudachiTangoTrie = sudachiTangoTrie,
            sudachiTokenArray = sudachiTokenArray,
            succinctBitVectorLBSSudachiYomi = sudachiSuccinctBitVectorLBSYomi,
            succinctBitVectorSudachiTangoLBS = sudachiSuccinctBitVectorLBSTango,
            succinctBitVectorSudachiTokenArray = sudachiSuccinctBitVectorTokenArray,
            succinctBitVectorIsLeafSudachiYomi = sudachiSuccinctBitVectorIsLeaf,
            neologdYomiTrie = neologdYomiTrie,
            neologdTangoTrie = neologdTangoTrie,
            neologdTokenArray = neologdTokenArray,
            succinctBitVectorLBSneologdYomi = neologdSuccinctBitVectorLBSYomi,
            succinctBitVectorneologdTangoLBS = neologdSuccinctBitVectorLBSTango,
            succinctBitVectorneologdTokenArray = neologdSuccinctBitVectorTokenArray,
            succinctBitVectorIsLeafneologdYomi = neologdSuccinctBitVectorIsLeaf,
            enableTypoCorrectionJapaneseFlick = enableTypoCorrectionJapaneseFlick,
            typoCorrectionOffsetScore = typoCorrectionOffsetScore,
            graphNodeDedupMode = graphNodeDedupModeForCurrentDictionary(),
            mozcNodeAttributeTable = mozcNodeAttributeTableForCurrentDictionary(),
            beamWidth = beamWidth,
        )

        val resultNBestFinalDeferred: List<Candidate> = resolveFullSentenceNBest(
            input = input,
            graph = graph,
            n = n,
            beamWidth = beamWidth,
            conversionContext = conversionContext,
            fullSentenceResolver = fullSentenceResolver,
        )
        conversionContext.ensureActive()

        if (input.isDigitsOnly()) {
            // 1. Generate full-width, time, and date candidates as before.
            val fullWidth = Candidate(
                string = input.toFullWidthDigitsEfficient(),
                type = 22,
                length = input.length.toUByte(),
                score = 8000,
                leftId = 2040,
                rightId = 2040
            )
            val halfWidth = Candidate(
                string = input.convertFullWidthToHalfWidth(),
                type = 31,
                length = input.length.toUByte(),
                score = 8000,
                leftId = 2040,
                rightId = 2040
            )
            val timeConversion = createCandidatesForTime(input)
            val dateConversion = createCandidatesForDateInDigit(input)

            // 2. Correctly generate number-to-Kanji/comma candidates.
            val numberValue = input.toLongOrNull() // Safely convert the digit string to a number.
            val numberCandidates = if (numberValue != null) {
                buildList {
                    // Full Kanji style (e.g., 百二十三)
                    add(
                        Candidate(
                            string = numberValue.toKanji(),
                            type = 17, // Using 17 for Kanji
                            score = 2000,
                            length = input.length.toUByte(),
                            leftId = 2040,
                            rightId = 2040
                        )
                    )
                    // Comma-separated style (e.g., 1,234)
                    add(
                        Candidate(
                            string = input.addCommasToNumber(),
                            type = 19,
                            score = 8001,
                            length = input.length.toUByte(),
                            leftId = 2040,
                            rightId = 2040
                        )
                    )
                    // Original number string itself (e.g., 123)
                    add(
                        Candidate(
                            string = input,
                            type = 18,
                            score = 8002,
                            length = input.length.toUByte(),
                            leftId = 2040,
                            rightId = 2040
                        )
                    )
                    // Mixed Kanji style (e.g., 12万3456)
                    add(
                        Candidate(
                            string = numberValue.convertToKanjiNotation(),
                            type = 23, // Using a different type for this style
                            score = 7900, // Lower score for the mixed style
                            length = input.length.toUByte(),
                            leftId = 2040,
                            rightId = 2040
                        )
                    )
                }
            } else {
                emptyList()
            }

            val superscriptCandidate = Candidate(
                string = input.toSuperscriptDigits(),
                type = 21,
                score = 8000,
                length = input.length.toUByte(),
                leftId = 2040,
                rightId = 2040
            )

            val subscriptCandidate = Candidate(
                string = input.toSubscriptDigits(),
                type = 20,
                score = 8001,
                length = input.length.toUByte(),
                leftId = 2040,
                rightId = 2040
            )

            val valueBasedCandidates = if (predictionConfig.showSymbolCandidates && numberValue != null) {
                createValueBasedSymbolCandidates(numberValue, input.length.toUByte())
            } else {
                emptyList()
            }

            // 3. Combine and return all generated candidates.
            return resultNBestFinalDeferred + timeConversion + dateConversion + fullWidth + halfWidth + numberCandidates + superscriptCandidate + subscriptCandidate + valueBasedCandidates
        }

        if (input.containsDigit() && input.containsFullWidthNumber()) {
            val resultWithHankaku = addHalfWidthCandidates(resultNBestFinalDeferred)

            val finalList = resultWithHankaku.sortedBy { it.score }

            // 3. Combine and return all generated candidates.
            return finalList
        }

        val hirakanaAndKana = listOf(
            Candidate(input, 3, input.length.toUByte(), 6000),
            Candidate(input.hiraToKata(), 4, input.length.toUByte(), 6000),
            Candidate(input.toHankakuKatakana(), 31, input.length.toUByte(), 6000)
        )

        val singleKanjiListDeferred = deferredFromDictionarySingleKanji(
            input = input,
            yomiTrie = singleKanjiYomiTrie,
            tokenArray = singleKanjiTokenArray,
            tangoTrie = singleKanjiTangoTrie,
            succinctBitVectorLBSYomi = singleKanjiSuccinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = singleKanjiSuccinctBitVectorIsLeafYomi,
            succinctBitVectorTokenArray = singleKanjiSuccinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = singleKanjiSuccinctBitVectorTangoLBS,
            type = 7
        )

        val englishDeferred = if (input.isAllEnglishLetters()) {
            getEnglishCandidates(
                input = input,
                enableTypoCorrection = enableTypoCorrectionQwertyEnglish,
                enablePrediction = predictionConfig.englishPredictionEnabled,
            )
        } else if (input.isAllFullWidthAscii()) {
            getEnglishCandidates(
                input = input.toHankakuAlphabet(),
                enableTypoCorrection = enableTypoCorrectionQwertyEnglish,
                enablePrediction = predictionConfig.englishPredictionEnabled,
            )
        } else {
            emptyList()
        }

        val englishZenkaku = if (input.isAllHalfWidthAscii()) {
            val fullWidthInput = input.toFullWidth()
            listOf(
                Candidate(
                    string = input,
                    type = (1).toByte(),
                    length = input.length.toUByte(),
                    score = 4000
                ), Candidate(
                    string = input.replaceFirstChar { it.uppercaseChar() },
                    type = (1).toByte(),
                    length = input.length.toUByte(),
                    score = 4001
                ), Candidate(
                    string = input.uppercase(),
                    type = (1).toByte(),
                    length = input.length.toUByte(),
                    score = 4002
                ), Candidate(
                    string = fullWidthInput.lowercase(),
                    type = (30).toByte(),
                    length = input.length.toUByte(),
                    score = 30000
                ), Candidate(
                    string = fullWidthInput.uppercase(),
                    type = (30).toByte(),
                    length = input.length.toUByte(),
                    score = 30000
                )
            )
        } else {
            emptyList()
        }

        val emojiCommonPrefixDeferred = deferredPredictionEmojiSymbols(
            input = input,
            yomiTrie = emojiYomiTrie,
            succinctBitVector = emojiSuccinctBitVectorLBSYomi,
            predictionConfig = predictionConfig,
            enabled = predictionConfig.showEmojiCandidates,
        )

        val symbolCommonPrefixDeferred = deferredPredictionEmojiSymbols(
            input = input,
            yomiTrie = symbolYomiTrie,
            succinctBitVector = symbolSuccinctBitVectorLBSYomi,
            predictionConfig = predictionConfig,
            enabled = predictionConfig.showSymbolCandidates,
        )

        val emojiListDeferred = deferredFromDictionarySymbols(
            input = input,
            commonPrefixListString = emojiCommonPrefixDeferred,
            yomiTrie = emojiYomiTrie,
            tokenArray = emojiTokenArray,
            tangoTrie = emojiTangoTrie,
            succinctBitVectorLBSYomi = emojiSuccinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = emojiSuccinctBitVectorIsLeafYomi,
            succinctBitVectorTokenArray = emojiSuccinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = emojiSuccinctBitVectorTangoLBS,
            type = 11,
            predictionConfig = predictionConfig,
        )

        val symbolListDeferred = deferredFromDictionarySymbols(
            input = input,
            commonPrefixListString = symbolCommonPrefixDeferred,
            yomiTrie = symbolYomiTrie,
            tokenArray = symbolTokenArray,
            tangoTrie = symbolTangoTrie,
            succinctBitVectorLBSYomi = symbolSuccinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = symbolSuccinctBitVectorIsLeafYomi,
            succinctBitVectorTokenArray = symbolSuccinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = symbolSuccinctBitVectorTangoLBS,
            type = 13,
            predictionConfig = predictionConfig,
        )

        if (input.length == 1) return resultNBestFinalDeferred.sortedBy { it.score } + (englishDeferred + englishZenkaku).sortedBy { it.score } + hirakanaAndKana + emojiListDeferred.sortedBy { it.score } + symbolListDeferred + singleKanjiListDeferred

        val yomiPartOfDeferred = if (input.length > 16) {
            emptyList()
        } else {
            systemYomiTrie.commonPrefixSearch(
                str = input, succinctBitVector = systemSuccinctBitVectorLBSYomi
            ).asReversed()
        }

        val readingCorrectionCommonPrefixDeferred = if (readingCorrectionDictionaryEnabled && predictionConfig.japanesePredictionEnabled && predictionConfig.readingCorrectionEnabled) {
            deferredPrediction(
                input = input,
                yomiTrie = readingCorrectionYomiTrie,
                succinctBitVector = readingCorrectionSuccinctBitVectorLBSYomi,
                predictionConfig = predictionConfig,
            )
        } else {
            emptyList()
        }

        val predictiveSearchResult: List<Candidate> =
            buildSystemPredictiveCandidates(input, predictionConfig)

        val yomiPartListDeferred: List<Candidate> = yomiPartOfDeferred.flatMap { yomi ->
            val termId = systemYomiTrie.getTermId(
                systemYomiTrie.getNodeIndex(
                    yomi,
                    systemSuccinctBitVectorLBSYomi,
                ), systemSuccinctBitVectorIsLeafYomi
            )
            systemTokenArray.getListDictionaryByYomiTermId(
                termId, succinctBitVector = systemSuccinctBitVectorTokenArray
            ).map {
                Candidate(
                    string = when (it.nodeId) {
                        -2 -> yomi
                        -1 -> yomi.hiraToKata()
                        else -> systemTangoTrie.getLetter(
                            it.nodeId, systemSuccinctBitVectorTangoLBS
                        )
                    },
                    type = if (yomi.length == input.length) 2 else 5,
                    length = yomi.length.toUByte(),
                    score = it.wordCost.toInt(),
                    leftId = systemTokenArray.leftIds[it.posTableIndex.toInt()],
                    rightId = systemTokenArray.rightIds[it.posTableIndex.toInt()]
                )
            }
        }

        val readingCorrectionListDeferred: List<Candidate> =
            readingCorrectionCommonPrefixDeferred.flatMap { yomi ->
                val termId = readingCorrectionYomiTrie.getTermIdShortArray(
                    readingCorrectionYomiTrie.getNodeIndex(
                        yomi, readingCorrectionSuccinctBitVectorLBSYomi
                    ), readingCorrectionSuccinctBitVectorIsLeafYomi
                )
                readingCorrectionTokenArray.getListDictionaryByYomiTermIdShortArray(
                    termId, readingCorrectionSuccinctBitVectorTokenArray
                ).map {
                    Candidate(
                        string = when (it.nodeId) {
                            -2 -> yomi
                            -1 -> yomi.hiraToKata()
                            else -> readingCorrectionTangoTrie.getLetterShortArray(
                                it.nodeId, readingCorrectionSuccinctBitVectorTangoLBS
                            )
                        },
                        type = 15,
                        length = yomi.length.toUByte(),
                        score = if (yomi.length == input.length) {
                            it.wordCost.toInt() + 4000
                        } else {
                            it.wordCost.toInt() + predictionConfig.completionPenalty(
                                input.length,
                                yomi.length,
                                penaltyPerCharacter = 8_000,
                                longInputFlatPenalty = null,
                            )
                        },
                        leftId = readingCorrectionTokenArray.leftIds[it.posTableIndex.toInt()],
                        rightId = readingCorrectionTokenArray.rightIds[it.posTableIndex.toInt()]
                    )
                }
            }

        val listOfDictionaryToday: List<Candidate> = createTemporalDictionaryCandidates(input)

        val convertYearToEra: List<Candidate> = when {
            input.matches(Regex("""\d{1,4}ねん""")) -> {
                val year = input.removeSuffix("ねん").toIntOrNull()
                if (year != null) createCandidatesForEra(year, input) else emptyList()
            }

            else -> emptyList()
        }

        val numbersDeferred = generateNumberCandidates(
            input = input,
            showSymbolCandidates = predictionConfig.showSymbolCandidates,
        )

        val cleanSudachiList = getCleanSudachi(input, predictionConfig)
        val neologdList = getNeologd(input, predictionConfig)

        val resultList =
            resultNBestFinalDeferred + readingCorrectionListDeferred + predictiveSearchResult + cleanSudachiList + neologdList + listOfDictionaryToday + numbersDeferred + convertYearToEra

        val resultListFinal =
            resultList.sortedWith(compareBy<Candidate> { it.score }.thenBy { it.string })

        return resultListFinal + (englishDeferred + englishZenkaku).sortedBy { it.score } + emojiListDeferred.sortedBy { it.score } + hirakanaAndKana + yomiPartListDeferred + symbolListDeferred + singleKanjiListDeferred

    }

    suspend fun getCandidatesWithoutPrediction(
        input: String,
        n: Int,
        userDictionaryRepository: UserDictionaryRepository?,
        learnRepository: LearnRepository?,
        typoCorrectionOffsetScore: Int,
        beamWidth: Int = 20,
        predictionConfig: PredictionConfig = PredictionConfig(),
        fullSentenceResolver: FullSentenceCandidateResolver? = null,
    ): List<Candidate> {
        val conversionContext = currentCoroutineContext()

        val graph = graphBuilder.constructGraph(
            input,
            systemYomiTrie,
            systemTangoTrie,
            systemTokenArray,
            succinctBitVectorLBSYomi = systemSuccinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = systemSuccinctBitVectorIsLeafYomi,
            succinctBitVectorTokenArray = systemSuccinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = systemSuccinctBitVectorTangoLBS,
            userDictionaryRepository = userDictionaryRepository,
            learnRepository = if (fullSentenceResolver != null) null else learnRepository,
            sudachiYomiTrie = sudachiYomiTrie,
            sudachiTangoTrie = sudachiTangoTrie,
            sudachiTokenArray = sudachiTokenArray,
            succinctBitVectorLBSSudachiYomi = sudachiSuccinctBitVectorLBSYomi,
            succinctBitVectorSudachiTangoLBS = sudachiSuccinctBitVectorLBSTango,
            succinctBitVectorSudachiTokenArray = sudachiSuccinctBitVectorTokenArray,
            succinctBitVectorIsLeafSudachiYomi = sudachiSuccinctBitVectorIsLeaf,
            neologdYomiTrie = neologdYomiTrie,
            neologdTangoTrie = neologdTangoTrie,
            neologdTokenArray = neologdTokenArray,
            succinctBitVectorLBSneologdYomi = neologdSuccinctBitVectorLBSYomi,
            succinctBitVectorneologdTangoLBS = neologdSuccinctBitVectorLBSTango,
            succinctBitVectorneologdTokenArray = neologdSuccinctBitVectorTokenArray,
            succinctBitVectorIsLeafneologdYomi = neologdSuccinctBitVectorIsLeaf,
            typoCorrectionOffsetScore = typoCorrectionOffsetScore,
            graphNodeDedupMode = graphNodeDedupModeForCurrentDictionary(),
            mozcNodeAttributeTable = mozcNodeAttributeTableForCurrentDictionary(),
            beamWidth = beamWidth,
        )

        val resultNBestFinalDeferred: List<Candidate> = resolveFullSentenceNBest(
            input = input,
            graph = graph,
            n = n,
            beamWidth = beamWidth,
            conversionContext = conversionContext,
            fullSentenceResolver = fullSentenceResolver,
        )
        conversionContext.ensureActive()

        if (input.isDigitsOnly()) {
            // 1. Generate full-width, time, and date candidates as before.
            val fullWidth = Candidate(
                string = input.toFullWidthDigitsEfficient(),
                type = 22,
                length = input.length.toUByte(),
                score = 8000,
                leftId = 2040,
                rightId = 2040
            )
            val halfWidth = Candidate(
                string = input.convertFullWidthToHalfWidth(),
                type = 31,
                length = input.length.toUByte(),
                score = 8000,
                leftId = 2040,
                rightId = 2040
            )
            val timeConversion = createCandidatesForTime(input)
            val dateConversion = createCandidatesForDateInDigit(input)

            // 2. Correctly generate number-to-Kanji/comma candidates.
            val numberValue = input.toLongOrNull() // Safely convert the digit string to a number.
            val numberCandidates = if (numberValue != null) {
                buildList {
                    // Full Kanji style (e.g., 百二十三)
                    add(
                        Candidate(
                            string = numberValue.toKanji(),
                            type = 17, // Using 17 for Kanji
                            score = 2000,
                            length = input.length.toUByte(),
                            leftId = 2040,
                            rightId = 2040
                        )
                    )
                    // Comma-separated style (e.g., 1,234)
                    add(
                        Candidate(
                            string = input.addCommasToNumber(),
                            type = 19,
                            score = 8001,
                            length = input.length.toUByte(),
                            leftId = 2040,
                            rightId = 2040
                        )
                    )
                    // Original number string itself (e.g., 123)
                    add(
                        Candidate(
                            string = input,
                            type = 18,
                            score = 8002,
                            length = input.length.toUByte(),
                            leftId = 2040,
                            rightId = 2040
                        )
                    )
                    // Mixed Kanji style (e.g., 12万3456)
                    add(
                        Candidate(
                            string = numberValue.convertToKanjiNotation(),
                            type = 23, // Using a different type for this style
                            score = 7900, // Lower score for the mixed style
                            length = input.length.toUByte(),
                            leftId = 2040,
                            rightId = 2040
                        )
                    )
                }
            } else {
                emptyList()
            }

            val superscriptCandidate = Candidate(
                string = input.toSuperscriptDigits(),
                type = 21,
                score = 8000,
                length = input.length.toUByte(),
                leftId = 2040,
                rightId = 2040
            )

            val subscriptCandidate = Candidate(
                string = input.toSubscriptDigits(),
                type = 20,
                score = 8001,
                length = input.length.toUByte(),
                leftId = 2040,
                rightId = 2040
            )

            val valueBasedCandidates = if (predictionConfig.showSymbolCandidates && numberValue != null) {
                createValueBasedSymbolCandidates(numberValue, input.length.toUByte())
            } else {
                emptyList()
            }

            // 3. Combine and return all generated candidates.
            return resultNBestFinalDeferred + timeConversion + dateConversion + fullWidth + halfWidth + numberCandidates + superscriptCandidate + subscriptCandidate + valueBasedCandidates
        }

        if (input.containsDigit() && input.containsFullWidthNumber()) {
            val resultWithHankaku = addHalfWidthCandidates(resultNBestFinalDeferred)
            val finalList = resultWithHankaku.sortedBy { it.score }
            return finalList
        }

        val hirakanaAndKana = listOf(
            Candidate(input, 3, input.length.toUByte(), 6000),
            Candidate(input.hiraToKata(), 4, input.length.toUByte(), 6000),
            Candidate(input.toHankakuKatakana(), 31, input.length.toUByte(), 6000)
        )

        val emojiCommonPrefixDeferred = deferredPredictionEmojiSymbols(
            input = input,
            yomiTrie = emojiYomiTrie,
            succinctBitVector = emojiSuccinctBitVectorLBSYomi,
            predictionConfig = predictionConfig,
            enabled = predictionConfig.showEmojiCandidates,
        )

        val symbolCommonPrefixDeferred = deferredPredictionEmojiSymbols(
            input = input,
            yomiTrie = symbolYomiTrie,
            succinctBitVector = symbolSuccinctBitVectorLBSYomi,
            predictionConfig = predictionConfig,
            enabled = predictionConfig.showSymbolCandidates,
        )

        val emojiListDeferred = deferredFromDictionarySymbols(
            input = input,
            commonPrefixListString = emojiCommonPrefixDeferred,
            yomiTrie = emojiYomiTrie,
            tokenArray = emojiTokenArray,
            tangoTrie = emojiTangoTrie,
            succinctBitVectorLBSYomi = emojiSuccinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = emojiSuccinctBitVectorIsLeafYomi,
            succinctBitVectorTokenArray = emojiSuccinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = emojiSuccinctBitVectorTangoLBS,
            type = 11,
            predictionConfig = predictionConfig,
        )

        val symbolListDeferred = deferredFromDictionarySymbols(
            input = input,
            commonPrefixListString = symbolCommonPrefixDeferred,
            yomiTrie = symbolYomiTrie,
            tokenArray = symbolTokenArray,
            tangoTrie = symbolTangoTrie,
            succinctBitVectorLBSYomi = symbolSuccinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = symbolSuccinctBitVectorIsLeafYomi,
            succinctBitVectorTokenArray = symbolSuccinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = symbolSuccinctBitVectorTangoLBS,
            type = 13,
            predictionConfig = predictionConfig,
        )

        val singleKanjiListDeferred = deferredFromDictionarySingleKanji(
            input = input,
            yomiTrie = singleKanjiYomiTrie,
            tokenArray = singleKanjiTokenArray,
            tangoTrie = singleKanjiTangoTrie,
            succinctBitVectorLBSYomi = singleKanjiSuccinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = singleKanjiSuccinctBitVectorIsLeafYomi,
            succinctBitVectorTokenArray = singleKanjiSuccinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = singleKanjiSuccinctBitVectorTangoLBS,
            type = 7
        )

        val symbolCommonPrefixDeferredHalfWidth =
            if (predictionConfig.showSymbolCandidates && input.all { !it.isLetterOrDigit() && !it.isWhitespace() }) listOf(input.convertFullWidthToHalfWidth())
            else emptyList()

        val symbolHalfWidthListDeferred =
            if (symbolCommonPrefixDeferredHalfWidth.isEmpty()) emptyList() else deferredFromDictionary(
                commonPrefixListString = symbolCommonPrefixDeferredHalfWidth,
                yomiTrie = symbolYomiTrie,
                tokenArray = symbolTokenArray,
                tangoTrie = symbolTangoTrie,
                succinctBitVectorLBSYomi = symbolSuccinctBitVectorLBSYomi,
                succinctBitVectorIsLeafYomi = symbolSuccinctBitVectorIsLeafYomi,
                succinctBitVectorTokenArray = symbolSuccinctBitVectorTokenArray,
                succinctBitVectorTangoLBS = symbolSuccinctBitVectorTangoLBS,
                type = 21
            )

        val englishDeferred = if (input.isAllEnglishLetters()) {
            getEnglishCandidates(
                input = input,
                enablePrediction = predictionConfig.englishPredictionEnabled,
            )
        } else if (input.isAllFullWidthAscii()) {
            getEnglishCandidates(
                input = input.toHankakuAlphabet(),
                enablePrediction = predictionConfig.englishPredictionEnabled,
            )
        } else {
            emptyList()
        }

        val englishZenkaku = if (input.isAllHalfWidthAscii()) {
            val fullWidthInput = input.toFullWidth()
            listOf(
                Candidate(
                    string = fullWidthInput.lowercase(),
                    type = (30).toByte(),
                    length = input.length.toUByte(),
                    score = 30000
                ), Candidate(
                    string = fullWidthInput.uppercase(),
                    type = (30).toByte(),
                    length = input.length.toUByte(),
                    score = 30000
                )
            )
        } else {
            emptyList()
        }

        if (input.length == 1) return resultNBestFinalDeferred.sortedBy { it.score } + (englishDeferred + englishZenkaku).sortedBy { it.score } + hirakanaAndKana + emojiListDeferred + symbolListDeferred + symbolHalfWidthListDeferred + singleKanjiListDeferred

        val yomiPartOfDeferred = if (input.length > 16) {
            emptyList()
        } else {
            systemYomiTrie.commonPrefixSearch(
                str = input, succinctBitVector = systemSuccinctBitVectorLBSYomi
            ).asReversed()
        }

        val readingCorrectionCommonPrefixDeferred = if (readingCorrectionDictionaryEnabled && predictionConfig.japanesePredictionEnabled && predictionConfig.readingCorrectionEnabled) {
            deferredPrediction(
                input = input,
                yomiTrie = readingCorrectionYomiTrie,
                succinctBitVector = readingCorrectionSuccinctBitVectorLBSYomi,
                predictionConfig = predictionConfig,
            )
        } else {
            emptyList()
        }

        val yomiPartListDeferred: List<Candidate> = yomiPartOfDeferred.flatMap { yomi ->
            val termId = systemYomiTrie.getTermId(
                systemYomiTrie.getNodeIndex(
                    yomi,
                    systemSuccinctBitVectorLBSYomi,
                ), systemSuccinctBitVectorIsLeafYomi
            )
            systemTokenArray.getListDictionaryByYomiTermId(
                termId, succinctBitVector = systemSuccinctBitVectorTokenArray
            ).map {
                Candidate(
                    string = when (it.nodeId) {
                        -2 -> yomi
                        -1 -> yomi.hiraToKata()
                        else -> systemTangoTrie.getLetter(
                            it.nodeId, systemSuccinctBitVectorTangoLBS
                        )
                    },
                    type = if (yomi.length == input.length) 2 else 5,
                    length = yomi.length.toUByte(),
                    score = it.wordCost.toInt(),
                    leftId = systemTokenArray.leftIds[it.posTableIndex.toInt()],
                    rightId = systemTokenArray.rightIds[it.posTableIndex.toInt()]
                )
            }
        }

        val readingCorrectionListDeferred: List<Candidate> =
            readingCorrectionCommonPrefixDeferred.flatMap { yomi ->
                val termId = readingCorrectionYomiTrie.getTermIdShortArray(
                    readingCorrectionYomiTrie.getNodeIndex(
                        yomi, readingCorrectionSuccinctBitVectorLBSYomi
                    ), readingCorrectionSuccinctBitVectorIsLeafYomi
                )
                readingCorrectionTokenArray.getListDictionaryByYomiTermIdShortArray(
                    termId, readingCorrectionSuccinctBitVectorTokenArray
                ).map {
                    Candidate(
                        string = when (it.nodeId) {
                            -2 -> yomi
                            -1 -> yomi.hiraToKata()
                            else -> readingCorrectionTangoTrie.getLetterShortArray(
                                it.nodeId, readingCorrectionSuccinctBitVectorTangoLBS
                            )
                        },
                        type = 15,
                        length = yomi.length.toUByte(),
                        score = if (yomi.length == input.length) {
                            it.wordCost.toInt() + 4000
                        } else {
                            it.wordCost.toInt() + predictionConfig.completionPenalty(
                                input.length,
                                yomi.length,
                                penaltyPerCharacter = 8_000,
                                longInputFlatPenalty = null,
                            )
                        },
                        leftId = readingCorrectionTokenArray.leftIds[it.posTableIndex.toInt()],
                        rightId = readingCorrectionTokenArray.rightIds[it.posTableIndex.toInt()]
                    )
                }
            }

        val listOfDictionaryToday: List<Candidate> = createTemporalDictionaryCandidates(input)

        val convertYearToEra: List<Candidate> = when {
            input.matches(Regex("""\d{1,4}ねん""")) -> {
                val year = input.removeSuffix("ねん").toIntOrNull()
                if (year != null) createCandidatesForEra(year, input) else emptyList()
            }

            else -> emptyList()
        }

        val numbersDeferred = generateNumberCandidates(
            input = input,
            showSymbolCandidates = predictionConfig.showSymbolCandidates,
        )

        val cleanSudachiList = getCleanSudachi(input, predictionConfig)
        val neologdList = getNeologd(input, predictionConfig)

        val resultList =
            resultNBestFinalDeferred + readingCorrectionListDeferred + cleanSudachiList + neologdList + listOfDictionaryToday + numbersDeferred + convertYearToEra

        val resultListFinal =
            resultList.sortedWith(compareBy<Candidate> { it.score }.thenBy { it.string })

        return resultListFinal + (englishDeferred + englishZenkaku).sortedBy { it.score } + symbolHalfWidthListDeferred + emojiListDeferred.sortedBy { it.score } + symbolListDeferred + hirakanaAndKana + yomiPartListDeferred + singleKanjiListDeferred

    }

    private fun getEnglishCandidates(
        input: String,
        enableTypoCorrection: Boolean = false,
        enablePrediction: Boolean,
    ): List<Candidate> = if (enablePrediction) {
        englishEngine.getCandidates(
            input = input,
            enableTypoCorrection = enableTypoCorrection,
        )
    } else {
        englishEngine.getCandidates(
            input = input,
            enableTypoCorrection = enableTypoCorrection,
            enablePrediction = false,
        )
    }

    fun getCandidatesEnglishKana(
        input: String,
        predictionConfig: PredictionConfig = PredictionConfig(),
    ): List<Candidate> {
        val inputToEnglish = input.replaceJapaneseCharactersForEnglish()
        val explicitDigitInput = input.takeIf { value ->
            value.isNotEmpty() && value.all { it in '0'..'9' || it in '０'..'９' }
        }
        val directJapaneseNumber = input.toNumber()
        val numberUnitCandidates = createCandidatesForJapaneseNumberWithUnit(input)
        val preferredNumberCandidate = when {
            numberUnitCandidates.isNotEmpty() -> numberUnitCandidates.first().string
            directJapaneseNumber != null -> directJapaneseNumber.second
            explicitDigitInput != null -> explicitDigitInput.convertFullWidthNumbersToHalfWidth()
            else -> null
        }
        val listJapaneseCandidates = buildList {
            add(Candidate(
                string = input, type = (1).toByte(), length = input.length.toUByte(), score = 3000
            ))
            add(Candidate(
                string = input.hiraToKata(),
                type = (1).toByte(),
                length = input.length.toUByte(),
                score = 3000
            ))
            add(Candidate(
                string = input.toHankakuKatakana(),
                type = (31).toByte(),
                length = input.length.toUByte(),
                score = 3000
            ))
            add(Candidate(
                string = inputToEnglish,
                type = (1).toByte(),
                length = input.length.toUByte(),
                score = 3000
            ))
            add(Candidate(
                string = inputToEnglish.replaceFirstChar { it.uppercaseChar() },
                type = (1).toByte(),
                length = input.length.toUByte(),
                score = 3000
            ))
            add(Candidate(
                string = inputToEnglish.uppercase(),
                type = (1).toByte(),
                length = input.length.toUByte(),
                score = 3000
            ))
            if (preferredNumberCandidate != null && preferredNumberCandidate != input) {
                add(Candidate(
                    string = preferredNumberCandidate,
                    type = (1).toByte(),
                    length = input.length.toUByte(),
                    score = 3000
                ))
            }
        }

        val digitCandidates = when {
            directJapaneseNumber != null -> createDigitCandidates(
                directJapaneseNumber.second, input.length.toUByte()
            )

            numberUnitCandidates.isNotEmpty() -> emptyList()
            explicitDigitInput != null -> createDigitCandidates(
                explicitDigitInput,
                input.length.toUByte(),
            )
            else -> emptyList()
        }

        val englishDeferred = if (input.isAllEnglishLetters()) {
            getEnglishCandidates(
                input = input,
                enablePrediction = predictionConfig.englishPredictionEnabled,
            )
        } else if (input.isAllFullWidthAscii()) {
            getEnglishCandidates(
                input = input.toHankakuAlphabet(),
                enablePrediction = predictionConfig.englishPredictionEnabled,
            )
        } else {
            emptyList()
        }

        val englishZenkaku = if (input.isAllHalfWidthAscii()) {
            val fullWidthInput = input.toFullWidth()
            listOf(
                Candidate(
                    string = fullWidthInput.lowercase(),
                    type = (30).toByte(),
                    length = input.length.toUByte(),
                    score = 30000
                ), Candidate(
                    string = fullWidthInput.uppercase(),
                    type = (30).toByte(),
                    length = input.length.toUByte(),
                    score = 30000
                )
            )
        } else {
            emptyList()
        }

        val numbersConverted =
            digitCandidates + numberUnitCandidates + (englishDeferred + englishZenkaku).sortedBy { it.score }
        val temporalCandidates = createTemporalDictionaryCandidates(input)

        return listJapaneseCandidates + numbersConverted + temporalCandidates
    }

    private fun createTemporalDictionaryCandidates(input: String): List<Candidate> = when (input) {
        "きょう" -> {
            val today = Calendar.getInstance()
            createCandidatesForDate(today, input)
        }

        "きのう" -> {
            val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
            createCandidatesForDate(yesterday, input)
        }

        "あした" -> {
            val tomorrow = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
            createCandidatesForDate(tomorrow, input)
        }

        "いま" -> {
            val now = Calendar.getInstance()
            createCandidatesForTime(now, input)
        }

        "ことし" -> createCandidatesForRelativeYear(input, yearOffset = 0)
        "きょねん" -> createCandidatesForRelativeYear(input, yearOffset = -1)
        "らいねん" -> createCandidatesForRelativeYear(input, yearOffset = 1)
        else -> emptyList()
    }

    private fun createCandidatesForRelativeYear(input: String, yearOffset: Int): List<Candidate> {
        val calendar = Calendar.getInstance().apply { add(Calendar.YEAR, yearOffset) }
        val year = calendar.get(Calendar.YEAR)
        val reiwaYear = year - 2018
        val zodiac = listOf(
            "子", "丑", "寅", "卯", "辰", "巳", "午", "未", "申", "酉", "戌", "亥"
        )[Math.floorMod(year - 4, 12)]
        val length = input.length.toUByte()

        val baseCandidates = mutableListOf(
            Candidate(
                string = "${year}年",
                type = 14,
                length = length,
                score = 7000,
                leftId = 1851,
                rightId = 1851
            ), Candidate(
                string = "${zodiac}年",
                type = 14,
                length = length,
                score = 7002,
                leftId = 1851,
                rightId = 1851
            )
        )

        if (reiwaYear > 0) {
            baseCandidates += Candidate(
                string = "令和${reiwaYear}年",
                type = 14,
                length = length,
                score = 7001,
                leftId = 1851,
                rightId = 1851
            )
            baseCandidates += Candidate(
                string = "R${reiwaYear}",
                type = 14,
                length = length,
                score = 7003,
                leftId = 1851,
                rightId = 1851
            )
        }

        return baseCandidates
    }

    private fun createDigitCandidates(inputDigits: String, inputLength: UByte): List<Candidate> {
        val halfWidthDigits = inputDigits.convertFullWidthNumbersToHalfWidth()
        val fullWidthDigits = halfWidthDigits.toFullWidthDigitsEfficient()

        val fullWidth = Candidate(
            string = fullWidthDigits,
            type = 22,
            length = inputLength,
            score = 8000,
            leftId = POS_ID_NUMBER_ARABIC,
            rightId = POS_ID_NUMBER_ARABIC
        )
        val halfWidth = Candidate(
            string = halfWidthDigits.convertFullWidthToHalfWidth(),
            type = 31,
            length = inputLength,
            score = 8000,
            leftId = POS_ID_NUMBER_ARABIC,
            rightId = POS_ID_NUMBER_ARABIC
        )
        val timeConversion = createCandidatesForTime(halfWidthDigits)
        val dateConversion = createCandidatesForDateInDigit(halfWidthDigits)

        val numberValue = halfWidthDigits.toLongOrNull()
        val numberCandidates = if (numberValue != null) {
            buildList {
                add(
                    Candidate(
                        string = numberValue.toKanji(),
                        type = 17,
                        score = 2000,
                        length = inputLength,
                        leftId = POS_ID_NUMBER_KANJI,
                        rightId = POS_ID_NUMBER_KANJI
                    )
                )
                add(
                    Candidate(
                        string = halfWidthDigits.addCommasToNumber(),
                        type = 19,
                        score = 8001,
                        length = inputLength,
                        leftId = POS_ID_NUMBER_SEPARATED,
                        rightId = POS_ID_NUMBER_SEPARATED
                    )
                )
                add(
                    Candidate(
                        string = halfWidthDigits,
                        type = 18,
                        score = 8002,
                        length = inputLength,
                        leftId = POS_ID_NUMBER_ARABIC,
                        rightId = POS_ID_NUMBER_ARABIC
                    )
                )
                add(
                    Candidate(
                        string = numberValue.convertToKanjiNotation(),
                        type = 23,
                        score = 7900,
                        length = inputLength,
                        leftId = POS_ID_NUMBER_KANJI,
                        rightId = POS_ID_NUMBER_KANJI
                    )
                )
            }
        } else {
            emptyList()
        }

        return listOf(fullWidth, halfWidth) + timeConversion + dateConversion + numberCandidates
    }

    private fun createCandidatesForJapaneseNumberWithUnit(input: String): List<Candidate> {
        val unitMappings = listOf(
            "にん" to "人", "えん" to "円", "ぷん" to "分", "ふん" to "分", "じ" to "時"
        )

        for ((readingSuffix, unit) in unitMappings) {
            if (!input.endsWith(readingSuffix) || input.length <= readingSuffix.length) continue

            val numberReading = normalizeJapaneseNumberReadingForCounter(
                input.removeSuffix(readingSuffix),
                readingSuffix,
            ) ?: continue
            val number = numberReading.toNumber() ?: continue
            val isTimeLike = unit == "時" || unit == "分"
            val rightId = if (unit == "時") POS_ID_COUNTER_TIME else POS_ID_COUNTER_GENERIC

            return listOf(
                Candidate(
                    string = "${number.second}$unit",
                    type = if (isTimeLike) CANDIDATE_TYPE_TIME else 18,
                    length = input.length.toUByte(),
                    score = 8000,
                    leftId = POS_ID_NUMBER_ARABIC,
                    rightId = rightId
                ), Candidate(
                    string = "${number.first}$unit",
                    type = if (isTimeLike) 30 else 22,
                    length = input.length.toUByte(),
                    score = 8001,
                    leftId = POS_ID_NUMBER_ARABIC,
                    rightId = rightId
                )
            )
        }

        return emptyList()
    }

    private fun normalizeJapaneseNumberReadingForCounter(
        numberReading: String,
        counterReading: String,
    ): String? {
        fun isStandaloneOrAfterPlace(alias: String): Boolean {
            if (numberReading == alias) return true
            val prefix = numberReading.dropLast(alias.length)
            return listOf("じゅう", "ひゃく", "せん", "まん", "おく", "ちょう")
                .any(prefix::endsWith)
        }

        // 「し」は単独の四としては有効だが、現在扱っている助数詞の
        // 直前では通常語との衝突が大きい（しじ、しえん、しにん等）。
        if (numberReading.endsWith("し") && isStandaloneOrAfterPlace("し")) return null
        if (counterReading != "じ") return numberReading

        return when {
            numberReading.endsWith("よ") && isStandaloneOrAfterPlace("よ") ->
                numberReading.dropLast(1) + "よん"
            numberReading.endsWith("く") && isStandaloneOrAfterPlace("く") ->
                numberReading.dropLast(1) + "きゅう"
            else -> numberReading
        }
    }

    fun getSymbolEmojiCandidates(): List<Emoji> = emojiTokenArray.getNodeIds().map { nodeId ->
        emojiTangoTrie.getLetterShortArray(nodeId, emojiSuccinctBitVectorTangoLBS)
    }.distinct().map { symbol ->
        Emoji(
            symbol = symbol, category = categorizeEmoji(symbol)
        )
    }.sortByEmojiCategory()

    fun getSymbolEmoticonCandidates(): List<Emoticon> = emoticonTokenArray.getNodeIds().map {
        emoticonTangoTrie.getLetterShortArray(
            it, emoticonSuccinctBitVectorTangoLBS
        )
    }.distinct().map { symbol ->
        Emoticon(
            symbol = symbol, category = symbol.toEmoticonCategory()
        )
    }

    fun getSymbolCandidates(): List<Symbol> {
        // Generate the initial list of symbols
        val initialSymbols = symbolTokenArray.getNodeIds().map {
            if (it >= 0) {
                // Corrected: Restored the original 'symbolTangoTrie' variable name
                symbolTangoTrie.getLetterShortArray(
                    it, symbolSuccinctBitVectorTangoLBS
                )
            } else {
                ""
            }
        }.distinct().filterNot { it.isBlank() }

        val filteredSymbols = if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            initialSymbols.filterNot { it.containsHentaigana() }
        } else {
            initialSymbols
        }

        return filteredSymbols.map { symbol ->
            Symbol(
                symbol = symbol, category = symbol.toSymbolCategory()
            )
        }
    }

    /**
     * 文字列に変体仮名が含まれているかを確認する拡張関数
     * 変体仮名のUnicode範囲: U+1B000..U+1B0FF
     */
    private fun String.containsHentaigana(): Boolean {
        return this.codePoints().anyMatch { codePoint ->
            codePoint in 0x1B000..0x1B0FF
        }
    }

    private fun createCandidatesForDate(
        calendar: Calendar, input: String
    ): List<Candidate> {
        val formatter1 = SimpleDateFormat("M/d", Locale.getDefault())
        val formatter2 = SimpleDateFormat("yyyy/MM/dd", Locale.getDefault())
        val formatter3 = SimpleDateFormat("M月d日(EEE)", Locale.getDefault())
        val formatterReiwa =
            "令和${calendar.get(Calendar.YEAR) - 2018}年${calendar.get(Calendar.MONTH) + 1}月${
                calendar.get(Calendar.DAY_OF_MONTH)
            }日"
        val formatterR06 = "R${calendar.get(Calendar.YEAR) - 2018}/${
            String.format(
                Locale.getDefault(), "%02d", calendar.get(Calendar.MONTH) + 1
            )
        }/${String.format(Locale.getDefault(), "%02d", calendar.get(Calendar.DAY_OF_MONTH))}"
        val dayOfWeek = SimpleDateFormat("EEEE", Locale.getDefault()).format(calendar.time)

        return listOf(
            Candidate(
                string = formatter1.format(calendar.time),  // M/d format
                type = 14,
                length = input.length.toUByte(),
                score = 7000,
                leftId = 1851,
                rightId = 1851
            ), Candidate(
                string = formatter2.format(calendar.time),  // yyyy/MM/dd format
                type = 14,
                length = input.length.toUByte(),
                score = 7000,
                leftId = 1851,
                rightId = 1851
            ), Candidate(
                string = formatter3.format(calendar.time),  // M月d日(曜日) format
                type = 14,
                length = input.length.toUByte(),
                score = 7000,
                leftId = 1851,
                rightId = 1851
            ), Candidate(
                string = formatterReiwa,  // 令和 format
                type = 14,
                length = input.length.toUByte(),
                score = 7000,
                leftId = 1851,
                rightId = 1851
            ), Candidate(
                string = formatterR06,  // Rxx/MM/dd format
                type = 14,
                length = input.length.toUByte(),
                score = 7000,
                leftId = 1851,
                rightId = 1851
            ), Candidate(
                string = dayOfWeek,  // 曜日 format
                type = 14,
                length = input.length.toUByte(),
                score = 7000,
                leftId = 1851,
                rightId = 1851
            )
        )
    }

    /**
     * 4桁の数字を時刻の候補に変換する。
     *
     * @param input "0000"から"2959"までの4桁の数字文字列。
     * @return 時刻の候補リスト。条件に合わない場合は空のリストを返す。
     */
    private fun createCandidatesForTime(input: String): List<Candidate> {
        // 入力が4桁の数字でない場合は早期リターン
        if (!input.matches(Regex("""\d{4}"""))) {
            return emptyList()
        }

        val number = input.toInt()

        // 全体の数値が 0 から 2959 の範囲内かチェック
        if (number !in 0..2959) {
            return emptyList()
        }

        // 下2桁（分）が 0 から 59 の範囲内かチェック
        val minutes = number % 100
        if (minutes > 59) { // Redundant 'minutes < 0' check removed
            return emptyList()
        }

        // 時間と分を2桁の文字列として取り出す
        val hoursStr = input.substring(0, 2)
        val minutesStr = input.substring(2, 4)

        val length = input.length.toUByte()

        // 2つのフォーマットの候補を作成
        val candidate1 = Candidate(
            string = "$hoursStr:$minutesStr",
            type = CANDIDATE_TYPE_TIME,
            length = length,
            score = 8000,
            leftId = 1851,
            rightId = 1851
        )

        val candidate2 = Candidate(
            string = "${hoursStr}時${minutesStr}分",
            type = CANDIDATE_TYPE_TIME,
            length = length,
            score = 8000,
            leftId = 1851,
            rightId = 1851
        )

        return listOf(candidate1, candidate2)
    }

    /**
     * 3桁または4桁の数字を月日の候補に変換する。
     *
     * @param input "101"から"1231"のような3桁または4桁の数字文字列。
     * @return 月日の候補リスト。条件に合わない場合は空のリストを返す。
     */
    private fun createCandidatesForDateInDigit(input: String): List<Candidate> {
        // 入力が3桁または4桁の数字でない場合は早期リターン
        if (!input.matches(Regex("""\d{3,4}"""))) {
            return emptyList()
        }

        // 最後の2桁を「日」、それより前を「月」として分割
        val dayStr = input.substring(input.length - 2)
        val monthStr = input.substring(0, input.length - 2)

        val month = monthStr.toInt()
        val day = dayStr.toInt()

        // 月が1から12の範囲内かチェック
        if (month !in 1..12) {
            return emptyList()
        }

        // 日が1から31の範囲内かチェック（簡略版）
        // ※より厳密にする場合は、月ごとの日数（30日、31日、閏年など）を考慮する必要があります。
        if (day !in 1..31) {
            return emptyList()
        }

        // 候補の文字列を作成（例: 5月12日）
        // .toInt()で変換しているため、"05"のような先頭のゼロは自動的に除去されます。
        val dateString = "${month}月${day}日"

        val length = input.length.toUByte()

        // 候補を作成
        val candidate = Candidate(
            string = dateString, type = 40,
            length = length, score = 8000, leftId = 1851, // 必要に応じて日付用のIDに変更
            rightId = 1851  // 必要に応じて日付用のIDに変更
        )

        return listOf(candidate)
    }

    private fun createCandidatesForEra(year: Int, input: String): List<Candidate> {
        // 元号名、開始年、終了年（null は現在まで）
        data class Era(val name: String, val start: Int, val end: Int?)

        val eras = listOf(
            Era("令和", 2019, null),    // 令和は継続中
            Era("平成", 1989, 2019),    // 平成は1989～2019
            Era("昭和", 1926, 1989),    // 昭和は1926～1989
            Era("大正", 1912, 1926),    // 大正は1912～1926
            Era("明治", 1868, 1912)     // 明治は1868～1912
        )

        val length = input.length.toUByte()

        fun formatEra(eraName: String, eraYear: Int) =
            eraName + if (eraYear == 1) "元年" else "${eraYear}年"

        return eras.filter { (_, start, end) ->
            year >= start && (end == null || year <= end)
        }.map { (name, start, _) ->
            val eraYear = year - start + 1
            Candidate(
                string = formatEra(name, eraYear),
                type = CANDIDATE_TYPE_ERA,
                length = length,
                score = 70000,
                leftId = 1851,
                rightId = 1851
            )
        }
    }

    private fun createCandidatesForTime(cal: Calendar, input: String): List<Candidate> {
        val hour24 = cal.get(Calendar.HOUR_OF_DAY)
        val minute = cal.get(Calendar.MINUTE)
        val minutePadded = minute.toString().padStart(2, '0')

        // 12時間表記と午前/午後
        val meridiem = if (hour24 < 12) "午前" else "午後"
        val hour12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }

        return listOf(
            // 例: "14時5分"
            Candidate(
                string = "${hour24}時${minute}分",
                type = 14,
                length = input.length.toUByte(),
                score = 7000,
                leftId = 1851,
                rightId = 1851
            ),
            // 例: "14:05"
            Candidate(
                string = "${
                    hour24.toString().padStart(2, '0')
                }:$minutePadded",
                type = 14,
                length = input.length.toUByte(),
                score = 7001,
                leftId = 1851,
                rightId = 1851
            ),
            // 例: "午後2時5分"
            Candidate(
                string = "$meridiem${hour12}時${minute}分",
                type = 14,
                length = input.length.toUByte(),
                score = 7003,
                leftId = 1851,
                rightId = 1851
            ),
            Candidate(
                string = "${hour12}時${minute}分",
                type = 14,
                length = input.length.toUByte(),
                score = 7004,
                leftId = 1851,
                rightId = 1851
            ),
            Candidate(
                string = "${
                    hour12.toString().padStart(2, '0')
                }:$minutePadded",
                type = 14,
                length = input.length.toUByte(),
                score = 7002,
                leftId = 1851,
                rightId = 1851
            ),
        )
    }

    private fun deferredFromDictionarySymbols(
        input: String,
        commonPrefixListString: List<String>,
        yomiTrie: LOUDSWithTermId,
        tokenArray: TokenArray,
        tangoTrie: LOUDS,
        succinctBitVectorLBSYomi: SuccinctBitVector,
        succinctBitVectorIsLeafYomi: SuccinctBitVector,
        succinctBitVectorTokenArray: SuccinctBitVector,
        succinctBitVectorTangoLBS: SuccinctBitVector,
        type: Byte,
        predictionConfig: PredictionConfig,
    ): List<Candidate> {
        return commonPrefixListString.flatMap { yomi ->
            if (input.length > yomi.length) {
                return@flatMap emptyList<Candidate>()
            }
            val termIdArray = yomiTrie.getTermIdShortArray(
                yomiTrie.getNodeIndex(yomi, succinctBitVectorLBSYomi), succinctBitVectorIsLeafYomi
            )
            tokenArray.getListDictionaryByYomiTermIdShortArray(
                termIdArray, succinctBitVectorTokenArray
            ).map { entry ->
                Candidate(
                    string = when (entry.nodeId) {
                        -2 -> yomi
                        -1 -> yomi.hiraToKata()
                        else -> tangoTrie.getLetterShortArray(
                            entry.nodeId, succinctBitVectorTangoLBS
                        )
                    },
                    type = type,
                    length = yomi.length.toUByte(),
                    score = entry.wordCost.toInt() + predictionConfig.completionPenalty(
                        inputLength = input.length,
                        readingLength = yomi.length,
                        penaltyPerCharacter = 1_000,
                        longInputFlatPenalty = null,
                    ),
                    leftId = tokenArray.leftIds[entry.posTableIndex.toInt()],
                    rightId = tokenArray.rightIds[entry.posTableIndex.toInt()]
                )
            }
        }
    }

    private fun deferredFromExtensionDictionary(
        input: String,
        commonPrefixListString: List<String>,
        yomiTrie: LOUDSWithTermId?,
        tokenArray: TokenArray?,
        tangoTrie: LOUDS?,
        succinctBitVectorLBSYomi: SuccinctBitVector?,
        succinctBitVectorIsLeafYomi: SuccinctBitVector?,
        succinctBitVectorTokenArray: SuccinctBitVector?,
        succinctBitVectorTangoLBS: SuccinctBitVector?,
        type: Byte,
        n: Int,
        predictionConfig: PredictionConfig,
    ): List<Candidate> = commonPrefixListString.flatMap { yomi ->
        if (yomiTrie == null) return emptyList()
        if (tokenArray == null) return emptyList()
        if (tangoTrie == null) return emptyList()
        if (succinctBitVectorLBSYomi == null) return emptyList()
        if (succinctBitVectorIsLeafYomi == null) return emptyList()
        if (succinctBitVectorTokenArray == null) return emptyList()
        if (succinctBitVectorTangoLBS == null) return emptyList()
        if (input.length > yomi.length) return emptyList()
        val termId = yomiTrie.getTermId(
            yomiTrie.getNodeIndex(
                yomi, succinctBitVectorLBSYomi
            ), succinctBitVectorIsLeafYomi
        )
        tokenArray.getListDictionaryByYomiTermId(
            termId, succinctBitVectorTokenArray
        ).map {
            Candidate(
                string = when (it.nodeId) {
                    -2 -> yomi
                    -1 -> yomi.hiraToKata()
                    else -> tangoTrie.getLetter(
                        it.nodeId, succinctBitVectorTangoLBS
                    )
                },
                type = type,
                length = yomi.length.toUByte(),
                score = it.wordCost.toInt() + predictionConfig.completionPenalty(
                    inputLength = input.length,
                    readingLength = yomi.length,
                    penaltyPerCharacter = 1_500,
                    longInputFlatPenalty = null,
                ),
                leftId = tokenArray.leftIds[it.posTableIndex.toInt()],
                rightId = tokenArray.rightIds[it.posTableIndex.toInt()]
            )
        }
    }.sortedBy { it.score }.take(n)

    private fun deferredFromDictionary(
        commonPrefixListString: List<String>,
        yomiTrie: LOUDSWithTermId,
        tokenArray: TokenArray,
        tangoTrie: LOUDS,
        succinctBitVectorLBSYomi: SuccinctBitVector,
        succinctBitVectorIsLeafYomi: SuccinctBitVector,
        succinctBitVectorTokenArray: SuccinctBitVector,
        succinctBitVectorTangoLBS: SuccinctBitVector,
        type: Byte
    ): List<Candidate> = buildList {
        commonPrefixListString.forEach { yomi ->
            val termId = yomiTrie.getTermIdShortArray(
                yomiTrie.getNodeIndex(
                    yomi, succinctBitVectorLBSYomi
                ), succinctBitVectorIsLeafYomi
            )
            tokenArray.forEachDictionaryByYomiTermIdShortArray(
                termId, succinctBitVectorTokenArray
            ) { posTableIndex, wordCost, nodeId ->
                add(
                    Candidate(
                        string = when (nodeId) {
                            -2 -> yomi
                            -1 -> yomi.hiraToKata()
                            else -> tangoTrie.getLetterShortArray(
                                nodeId, succinctBitVectorTangoLBS
                            )
                        },
                        type = type,
                        length = yomi.length.toUByte(),
                        score = wordCost.toInt(),
                        leftId = tokenArray.leftIds[posTableIndex.toInt()],
                        rightId = tokenArray.rightIds[posTableIndex.toInt()]
                    )
                )
            }
        }
    }

    private fun deferredFromDictionarySingleKanji(
        input: String,
        yomiTrie: LOUDSWithTermId,
        tokenArray: TokenArray,
        tangoTrie: LOUDS,
        succinctBitVectorLBSYomi: SuccinctBitVector,
        succinctBitVectorIsLeafYomi: SuccinctBitVector,
        succinctBitVectorTokenArray: SuccinctBitVector,
        succinctBitVectorTangoLBS: SuccinctBitVector,
        type: Byte
    ): List<Candidate> {
        val termIdArray = yomiTrie.getTermIdShortArray(
            yomiTrie.getNodeIndex(input, succinctBitVectorLBSYomi), succinctBitVectorIsLeafYomi
        )
        return buildList {
            tokenArray.forEachDictionaryByYomiTermIdShortArray(
                termIdArray, succinctBitVectorTokenArray
            ) { posTableIndex, wordCost, nodeId ->
                add(
                    Candidate(
                        string = when (nodeId) {
                            -2 -> input
                            -1 -> input.hiraToKata()
                            else -> tangoTrie.getLetterShortArray(
                                nodeId, succinctBitVectorTangoLBS
                            )
                        },
                        type = type,
                        length = input.length.toUByte(),
                        score = wordCost.toInt(),
                        leftId = tokenArray.leftIds[posTableIndex.toInt()],
                        rightId = tokenArray.rightIds[posTableIndex.toInt()]
                    )
                )
            }
        }
    }

    /**
     * Jasmine 予測変換用のシステム辞書前方一致補完候補を取得する。
     * 入力長 [minInputLength]..[maxInputLength] UTF-16 単位に対して追加 1..[maxLookahead] 文字の読みを探索し、
     * `(surface, reading)` ごとに最小コストを残して `(cost, reading, surface)` 昇順で上位 [limit] 件を返す。
     */
    fun getSystemCompletionHits(
        input: String,
        minInputLength: Int = 3,
        maxInputLength: Int = 16,
        maxLookahead: Int = 3,
        limit: Int = 16,
    ): List<SystemCompletionHit> {
        if (input.length !in minInputLength..maxInputLength || maxLookahead <= 0 || limit <= 0) {
            return emptyList()
        }
        val matches = systemYomiTrie.predictiveSearchWithNodeIndex(
            prefix = input,
            succinctBitVector = systemSuccinctBitVectorLBSYomi,
            minExtraLength = 1,
            maxExtraLength = maxLookahead,
        )
        if (matches.isEmpty()) return emptyList()

        val bestBySurfaceAndReading = LinkedHashMap<Pair<String, String>, SystemCompletionHit>(matches.size * 2)
        for (match in matches) {
            val reading = match.yomi
            val termId = systemYomiTrie.getTermId(match.nodeIndex, systemSuccinctBitVectorIsLeafYomi)
            if (termId < 0) continue
            systemTokenArray.forEachDictionaryByYomiTermId(
                termId,
                succinctBitVector = systemSuccinctBitVectorTokenArray,
            ) { posTableIndex, wordCost, nodeId ->
                val surface = when (nodeId) {
                    -2 -> reading
                    -1 -> reading.hiraToKata()
                    else -> systemTangoTrie.getLetter(nodeId, systemSuccinctBitVectorTangoLBS)
                }
                val cost = wordCost.toInt()
                val key = surface to reading
                val existing = bestBySurfaceAndReading[key]
                if (existing == null || cost < existing.cost) {
                    val posIdx = posTableIndex.toInt()
                    bestBySurfaceAndReading[key] = SystemCompletionHit(
                        surface = surface,
                        reading = reading,
                        cost = cost,
                        leftId = systemTokenArray.leftIds[posIdx],
                        rightId = systemTokenArray.rightIds[posIdx],
                    )
                }
            }
        }
        if (bestBySurfaceAndReading.isEmpty()) return emptyList()
        return bestBySurfaceAndReading.values
            .sortedWith(
                compareBy<SystemCompletionHit> { it.cost }
                    .thenBy { it.reading }
                    .thenBy { it.surface }
            )
            .take(limit)
    }

    private fun deferredPrediction(
        input: String,
        yomiTrie: LOUDSWithTermId,
        succinctBitVector: SuccinctBitVector,
        predictionConfig: PredictionConfig,
    ): List<String> {
        return yomiTrie.predictiveSearch(
            prefix = input, succinctBitVector = succinctBitVector
        ).filter { predictionConfig.acceptsJapaneseReading(input.length, it.length) }
    }

    private fun buildSystemPredictiveCandidates(
        input: String,
        predictionConfig: PredictionConfig,
    ): List<Candidate> {
        val systemCandidates = if (predictionConfig.systemDictionaryEnabled) {
            val systemPredictiveYomi = deferredPrediction(
                input = input,
                yomiTrie = systemYomiTrie,
                succinctBitVector = systemSuccinctBitVectorLBSYomi,
                predictionConfig = predictionConfig,
            )
            buildPredictiveCandidatesFromDictionary(
                input = input,
                yomiList = systemPredictiveYomi,
                yomiTrie = systemYomiTrie,
                tangoTrie = systemTangoTrie,
                tokenArray = systemTokenArray,
                succinctBitVectorLBSYomi = systemSuccinctBitVectorLBSYomi,
                succinctBitVectorIsLeafYomi = systemSuccinctBitVectorIsLeafYomi,
                succinctBitVectorTokenArray = systemSuccinctBitVectorTokenArray,
                succinctBitVectorTangoLBS = systemSuccinctBitVectorTangoLBS,
                predictionConfig = predictionConfig,
            )
        } else {
            emptyList()
        }

        return systemCandidates
            .sortedBy { it.score }
            .take(predictionConfig.normalizedSystemCandidateLimit)
    }

    private fun buildPredictiveCandidatesFromDictionary(
        input: String,
        yomiList: List<String>,
        yomiTrie: LOUDSWithTermId,
        tangoTrie: LOUDS,
        tokenArray: TokenArray,
        succinctBitVectorLBSYomi: SuccinctBitVector,
        succinctBitVectorIsLeafYomi: SuccinctBitVector,
        succinctBitVectorTokenArray: SuccinctBitVector,
        succinctBitVectorTangoLBS: SuccinctBitVector,
        predictionConfig: PredictionConfig,
    ): List<Candidate> {
        return buildList {
            yomiList.forEach { yomi ->
                if (yomi.length == input.length) return@forEach
                val nodeIndex =
                    yomiTrie.getNodeIndex(yomi, succinctBitVector = succinctBitVectorLBSYomi)
                if (nodeIndex <= 0) {
                    return@forEach
                }
                val termId = yomiTrie.getTermId(nodeIndex, succinctBitVectorIsLeafYomi)
                tokenArray.forEachDictionaryByYomiTermId(
                    termId,
                    succinctBitVector = succinctBitVectorTokenArray,
                ) { posTableIndex, wordCost, nodeId ->
                    val baseCost = wordCost.toInt()
                    val score = baseCost + predictionConfig.completionPenalty(
                        inputLength = input.length,
                        readingLength = yomi.length,
                    )
                    add(
                        Candidate(
                            string = when (nodeId) {
                                -2 -> yomi
                                -1 -> yomi.hiraToKata()
                                else -> tangoTrie.getLetter(nodeId, succinctBitVectorTangoLBS)
                            },
                            type = 9,
                            length = yomi.length.toUByte(),
                            score = score,
                            leftId = tokenArray.leftIds[posTableIndex.toInt()],
                            rightId = tokenArray.rightIds[posTableIndex.toInt()],
                        )
                    )
                }
            }
        }
    }

    private fun deferredPredictionEmojiSymbols(
        input: String,
        yomiTrie: LOUDSWithTermId,
        succinctBitVector: SuccinctBitVector,
        predictionConfig: PredictionConfig,
        enabled: Boolean,
    ): List<String> {
        if (!enabled) return emptyList()
        if (input.length > PredictionConfig.MAX_PREDICTION_INPUT_LENGTH) return emptyList()
        return yomiTrie.predictiveSearch(
            prefix = input, succinctBitVector = succinctBitVector
        ).filter {
            shouldIncludeSymbolEmojiReading(
                inputLength = input.length,
                readingLength = it.length,
                predictionConfig = predictionConfig,
            )
        }
    }

    private fun commonPrefixExtensionDictionary(
        input: String,
        yomiTrie: LOUDSWithTermId?,
        succinctBitVector: SuccinctBitVector?,
        predictionConfig: PredictionConfig,
    ): List<String> {
        if (!predictionConfig.japanesePredictionEnabled || !predictionConfig.externalMozcEnabled) return emptyList()
        if (input.length < predictionConfig.normalizedMinimumInputLength) return emptyList()
        if (yomiTrie == null) return emptyList()
        if (succinctBitVector == null) return emptyList()
        return yomiTrie.predictiveSearch(
            prefix = input, succinctBitVector = succinctBitVector
        ).filter { predictionConfig.acceptsJapaneseReading(input.length, it.length) }.asReversed()
    }

    fun getCleanSudachi(
        input: String,
        predictionConfig: PredictionConfig = PredictionConfig(),
    ): List<Candidate> {
        val commonPrefix = commonPrefixExtensionDictionary(
            input = input,
            yomiTrie = sudachiYomiTrie,
            succinctBitVector = sudachiSuccinctBitVectorLBSYomi,
            predictionConfig = predictionConfig,
        )
        return deferredFromExtensionDictionary(
            input = input,
            commonPrefixListString = commonPrefix,
            yomiTrie = sudachiYomiTrie,
            tokenArray = sudachiTokenArray,
            tangoTrie = sudachiTangoTrie,
            succinctBitVectorLBSYomi = sudachiSuccinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = sudachiSuccinctBitVectorIsLeaf,
            succinctBitVectorTokenArray = sudachiSuccinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = sudachiSuccinctBitVectorLBSTango,
            type = 25,
            n = 4,
            predictionConfig = predictionConfig,
        )
    }

    fun getNeologd(
        input: String,
        predictionConfig: PredictionConfig = PredictionConfig(),
    ): List<Candidate> {
        val commonPrefix = commonPrefixExtensionDictionary(
            input = input,
            yomiTrie = neologdYomiTrie,
            succinctBitVector = neologdSuccinctBitVectorLBSYomi,
            predictionConfig = predictionConfig,
        )
        return deferredFromExtensionDictionary(
            input = input,
            commonPrefixListString = commonPrefix,
            yomiTrie = neologdYomiTrie,
            tokenArray = neologdTokenArray,
            tangoTrie = neologdTangoTrie,
            succinctBitVectorLBSYomi = neologdSuccinctBitVectorLBSYomi,
            succinctBitVectorIsLeafYomi = neologdSuccinctBitVectorIsLeaf,
            succinctBitVectorTokenArray = neologdSuccinctBitVectorTokenArray,
            succinctBitVectorTangoLBS = neologdSuccinctBitVectorLBSTango,
            type = 26,
            n = 4,
            predictionConfig = predictionConfig,
        )
    }

    private fun generateNumberCandidates(
        input: String,
        showSymbolCandidates: Boolean = true,
    ): List<Candidate> {
        val numPair = input.toNumber()
        val expoPair = input.toNumberExponent()

        return if (numPair != null) {
            val (firstNum, secondNum) = numPair // firstNum: 全角, secondNum: 半角
            val numberAsLong = secondNum.toLongOrNull()

            // 候補リストを構築
            val candidates = mutableListOf<Candidate>()

            // 1. 伝統的な漢数字 (例: 十, 百二十三)
            if (numberAsLong != null) {
                candidates.add(
                    Candidate(
                        string = numberAsLong.toKanji(), type = 32, // 新しいタイプ
                        length = input.length.toUByte(), score = 8000, // 優先度を調整
                        leftId = POS_ID_NUMBER_KANJI, rightId = POS_ID_NUMBER_KANJI
                    )
                )
            }

            // 2. 単位付き漢数字 (例: 1億2345万)
            if (numberAsLong != null) {
                candidates.add(
                    Candidate(
                        string = numberAsLong.convertToKanjiNotation(),
                        type = 17,
                        length = input.length.toUByte(),
                        score = 8000,
                        leftId = POS_ID_NUMBER_KANJI,
                        rightId = POS_ID_NUMBER_KANJI
                    )
                )
            }

            // 3. 全角・半角数字 (例: １２３, 123)
            listOf(firstNum, secondNum).forEach {
                candidates.add(
                    Candidate(
                        string = it,
                        type = if (it == firstNum) (30).toByte() else (31).toByte(),
                        length = input.length.toUByte(),
                        score = 8002,
                        leftId = POS_ID_NUMBER_ARABIC,
                        rightId = POS_ID_NUMBER_ARABIC
                    )
                )
            }

            // 4. カンマ区切り数字 (例: 123,456)
            candidates.add(
                Candidate(
                    string = secondNum.addCommasToNumber(),
                    type = 19,
                    length = input.length.toUByte(),
                    score = 8001,
                    leftId = POS_ID_NUMBER_SEPARATED,
                    rightId = POS_ID_NUMBER_SEPARATED
                )
            )

            // 5. 指数表記 (例: 10⁸)
            if (expoPair != null) {
                candidates.add(
                    Candidate(
                        string = expoPair.first,
                        type = 20,
                        length = input.length.toUByte(),
                        score = 8003,
                        leftId = POS_ID_NUMBER_ARABIC,
                        rightId = POS_ID_NUMBER_ARABIC
                    )
                )
            }

            candidates += createJapaneseNumberValueBasedCandidates(
                input = input,
                showSymbolCandidates = showSymbolCandidates,
            )

            candidates

        } else {
            emptyList()
        }
    }

    /**
     * Candidate リストを処理し、
     * string に全角数字が含まれる場合、それを半角数字に変換した
     * 新しい Candidate をリストに追加します。
     *
     * @param originalData 元の Pair<List<Candidate>, List<Int>>
     * @return 元の候補と、半角変換された候補の両方を含む新しい Pair
     */
    private fun addHalfWidthCandidates(
        originalData: Pair<List<Candidate>, List<Int>>
    ): Pair<List<Candidate>, List<Int>> {

        val originalList = originalData.first
        val intList = originalData.second

        // flatMap を使ってリストを変換・拡張します
        val newList = originalList.flatMap { candidate ->
            // 1. string に全角数字が含まれているかチェック
            if (candidate.string.containsFullWidthNumber()) {

                // 2. 全角数字を半角に変換
                val newString = candidate.string.convertFullWidthNumbersToHalfWidth()

                // 3. 元の候補のコピーを作成し、string だけを新しい文字列に差し替え
                val newCandidate = candidate.copy(
                    string = newString, type = 31, score = candidate.score + 6000
                    // type, length, score など他のプロパティはそのままコピーされます
                )

                // 4. 元の候補 (例: １８時) と、
                //    新しい候補 (例: 18時) の両方をリストとして返す
                listOf(candidate, newCandidate)

            } else {
                // 5. 全角数字を含まない場合は、元の候補だけをリストとして返す
                listOf(candidate)
            }
        }.distinct() // 最後にリスト全体の重複を除去します

        // 6. 新しく作成した候補リストと、元の Int リストで Pair を再構築して返す
        return Pair(newList, intList)
    }

    /**
     * Candidate リストを処理し、
     * string に全角数字が含まれる場合、それを半角数字に変換した
     * 新しい Candidate をリストに追加します。
     *
     * @param originalList 元の List<Candidate>
     * @return 元の候補と、半角変換された候補の両方を含む新しい List
     */
    private fun addHalfWidthCandidates(
        originalList: List<Candidate>
    ): List<Candidate> {

        // flatMap を使ってリストを変換・拡張します
        val newList = originalList.flatMap { candidate ->
            // 1. string に全角数字が含まれているかチェック
            if (candidate.string.containsFullWidthNumber()) {

                // 2. 全角数字を半角に変換
                val newString = candidate.string.convertFullWidthAlnumToHalfWidth()

                // 3. 元の候補のコピーを作成し、string だけを新しい文字列に差し替え
                val newCandidate = candidate.copy(
                    string = newString, type = 31, score = candidate.score + 6000
                    // type, length, score など他のプロパティはそのままコピーされます
                )

                // 4. 元の候補 (例: １８時) と、
                //    新しい候補 (例: 18時) の両方をリストとして返す
                listOf(candidate, newCandidate)

            } else {
                // 5. 全角数字を含まない場合は、元の候補だけをリストとして返す
                listOf(candidate)
            }
        }.distinct() // 最後にリスト全体の重複を除去します

        // 6. 新しく作成した候補リストを返す
        return newList
    }

}
