package net.pakutoma.jasmine.converter.graph

import net.pakutoma.jasmine.Louds.LOUDS
import net.pakutoma.jasmine.Louds.with_term_id.LOUDSWithTermId
import net.pakutoma.jasmine.core.domain.extensions.hasNConsecutiveChars
import net.pakutoma.jasmine.dictionary.TokenArray
import net.pakutoma.jasmine.graph.CandidateSource
import net.pakutoma.jasmine.graph.MozcNodeAttributes
import net.pakutoma.jasmine.graph.MozcNodeType
import net.pakutoma.jasmine.graph.Node
import net.pakutoma.jasmine.hiraToKata
import net.pakutoma.jasmine.converter.Other.BOS
import net.pakutoma.jasmine.converter.bitset.SuccinctBitVector
import net.pakutoma.jasmine.converter.mozc.MozcNodeAttributeTable
import net.pakutoma.jasmine.converter.trace.GraphNodeTrace
import net.pakutoma.jasmine.ime_service.extensions.isAllHalfWidthAscii
import net.pakutoma.jasmine.learning.LearnedWordCostPolicy
import net.pakutoma.jasmine.learning.database.LearnedPosPairs
import net.pakutoma.jasmine.repository.ConversionLearnedWord
import net.pakutoma.jasmine.repository.LearnRepository
import net.pakutoma.jasmine.repository.UserDictionaryRepository
import net.pakutoma.jasmine.user_dictionary.PosMapper
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

class GraphBuilder {

    internal data class CachedGraph(
        val input: String,
        val signature: Int,
        val graph: MutableMap<Int, MutableList<Node>>,
    )

    internal class IncrementalGraph(
        override var reusedThroughEndIndex: Int,
        override val conversionSignature: Int,
        override var forwardDpReusableThroughEndIndex: Int = reusedThroughEndIndex,
    ) : LinkedHashMap<Int, MutableList<Node>>(), IncrementalGraphMetadata

    @Volatile
    private var cachedGraph: CachedGraph? = null

    private var symbolYomiTrie: LOUDSWithTermId? = null
    private var symbolTangoTrie: LOUDS? = null
    private var symbolTokenArray: TokenArray? = null
    private var symbolSuccinctBitVectorLBSYomi: SuccinctBitVector? = null
    private var symbolSuccinctBitVectorIsLeafYomi: SuccinctBitVector? = null
    private var symbolSuccinctBitVectorTokenArray: SuccinctBitVector? = null
    private var symbolSuccinctBitVectorTangoLBS: SuccinctBitVector? = null

    /**
     * 記号の辞書も格子の語にする (2026-10-28。あんど → ＆、から → 〜 など、コストは一律 4000)。
     * 記号の候補の一覧とは別に、変換の経路の中でも記号を選べるようにする。格子に渡すのは格子用の辞書 (assets/symbol_lattice、
     * LatticeSymbolDictionary。英字や数字だけの読みの語を入れていない) で、候補の記号の辞書 (assets/symbol) ではない (2026-11-08)。
     */
    fun updateSymbolDictionary(
        yomiTrie: LOUDSWithTermId?,
        tangoTrie: LOUDS?,
        tokenArray: TokenArray?,
        succinctBitVectorLBSYomi: SuccinctBitVector?,
        succinctBitVectorIsLeafYomi: SuccinctBitVector?,
        succinctBitVectorTokenArray: SuccinctBitVector?,
        succinctBitVectorTangoLBS: SuccinctBitVector?,
    ) {
        cachedGraph = null
        symbolYomiTrie = yomiTrie
        symbolTangoTrie = tangoTrie
        symbolTokenArray = tokenArray
        symbolSuccinctBitVectorLBSYomi = succinctBitVectorLBSYomi
        symbolSuccinctBitVectorIsLeafYomi = succinctBitVectorIsLeafYomi
        symbolSuccinctBitVectorTokenArray = succinctBitVectorTokenArray
        symbolSuccinctBitVectorTangoLBS = succinctBitVectorTangoLBS
    }

    fun containsExactWordInLatticeSymbolDictionary(reading: String, surface: String): Boolean {
        val localYomiTrie = symbolYomiTrie ?: return false
        val localTangoTrie = symbolTangoTrie ?: return false
        val localTokenArray = symbolTokenArray ?: return false
        val localLbsYomi = symbolSuccinctBitVectorLBSYomi ?: return false
        val localIsLeafYomi = symbolSuccinctBitVectorIsLeafYomi ?: return false
        val localTokenBitVector = symbolSuccinctBitVectorTokenArray ?: return false
        val localTangoLbs = symbolSuccinctBitVectorTangoLBS ?: return false
        return containsExactWordInDictionary(
            reading = reading,
            surface = surface,
            yomiTrie = localYomiTrie,
            tangoTrie = localTangoTrie,
            tokenArray = localTokenArray,
            bitVectorLbsYomi = localLbsYomi,
            bitVectorIsLeafYomi = localIsLeafYomi,
            bitVectorTokenArray = localTokenBitVector,
            bitVectorLbsTango = localTangoLbs,
        )
    }

    /**
     * グラフにノードを追加または更新する。
     * 同じ終了位置に【同じ単語】かつ【同じ品詞ID(l/r)】のノードが既に存在する場合、
     * 新しいノードのスコアが既存のノードよりも良ければ（低ければ）置き換える。
     * 品詞IDが異なる場合は、別のノードとしてリストに追加する。
     *
     * @param graph グラフ全体
     * @param endIndex ノードの終了インデックス
     * @param newNode 追加する新しいノード
     */
    private fun addOrUpdateNode(
        graph: MutableMap<Int, MutableList<Node>>,
        endIndex: Int,
        newNode: Node,
        mode: GraphNodeDedupMode,
        trace: MutableList<GraphNodeTrace>?,
        input: String,
        source: String,
    ) {
        val reusedThroughEndIndex = (graph as? IncrementalGraph)?.reusedThroughEndIndex ?: -1
        if (endIndex <= reusedThroughEndIndex) return
        val nodes = graph.computeIfAbsent(endIndex) { mutableListOf() }

        when (mode) {
            GraphNodeDedupMode.MOZC_KEEP_ALL -> {
                nodes.add(newNode)
                trace?.add(newNode.toTrace(input, endIndex, source, "ADDED"))
            }
            GraphNodeDedupMode.EXISTING_BY_TANGO_L_R -> {
                // tango, l, r の3つがすべて一致するノードを探す
                val existingNodeIndex = nodes.indexOfFirst {
                    it.tango == newNode.tango && it.l == newNode.l && it.r == newNode.r
                }

                if (existingNodeIndex != -1) {
                    // 完全に一致する既存ノードが見つかった場合
                    val existingNode = nodes[existingNodeIndex]
                    if (newNode.score < existingNode.score) {
                        // 新しいノードの方がスコアが良い（低い）ので置き換える
                        nodes[existingNodeIndex] = newNode
                        trace?.add(newNode.toTrace(input, endIndex, source, "REPLACED"))
                    } else {
                        trace?.add(newNode.toTrace(input, endIndex, source, "SKIPPED"))
                    }
                } else {
                    // 新しい単語、または、同じ単語だが品詞が異なる場合は、単純に追加する
                    nodes.add(newNode)
                    trace?.add(newNode.toTrace(input, endIndex, source, "ADDED"))
                }
            }
        }
    }

    private fun Node.toTrace(
        input: String,
        endIndex: Int,
        source: String,
        event: String,
    ): GraphNodeTrace =
        GraphNodeTrace(
            input = input,
            yomiUsed = yomiUsed,
            tango = tango,
            startPos = sPos,
            endPos = endIndex,
            leftId = l.toInt(),
            rightId = r.toInt(),
            wordCost = score,
            source = source,
            event = event,
        )

    suspend fun constructGraph(
        str: String,
        yomiTrie: LOUDSWithTermId,
        tangoTrie: LOUDS,
        tokenArray: TokenArray,
        succinctBitVectorLBSYomi: SuccinctBitVector,
        succinctBitVectorIsLeafYomi: SuccinctBitVector,
        succinctBitVectorTokenArray: SuccinctBitVector,
        succinctBitVectorTangoLBS: SuccinctBitVector,
        userDictionaryRepository: UserDictionaryRepository?,
        learnRepository: LearnRepository?,
        sudachiYomiTrie: LOUDSWithTermId? = null,
        sudachiTangoTrie: LOUDS? = null,
        sudachiTokenArray: TokenArray? = null,
        succinctBitVectorLBSSudachiYomi: SuccinctBitVector? = null,
        succinctBitVectorIsLeafSudachiYomi: SuccinctBitVector? = null,
        succinctBitVectorSudachiTokenArray: SuccinctBitVector? = null,
        succinctBitVectorSudachiTangoLBS: SuccinctBitVector? = null,
        neologdYomiTrie: LOUDSWithTermId? = null,
        neologdTangoTrie: LOUDS? = null,
        neologdTokenArray: TokenArray? = null,
        succinctBitVectorLBSneologdYomi: SuccinctBitVector? = null,
        succinctBitVectorIsLeafneologdYomi: SuccinctBitVector? = null,
        succinctBitVectorneologdTokenArray: SuccinctBitVector? = null,
        succinctBitVectorneologdTangoLBS: SuccinctBitVector? = null,
        enableTypoCorrectionJapaneseFlick: Boolean = false,
        typoCorrectionOffsetScore: Int,
        beamWidth: Int = 20,
        graphNodeDedupMode: GraphNodeDedupMode = GraphNodeDedupMode.EXISTING_BY_TANGO_L_R,
        mozcNodeAttributeTable: MozcNodeAttributeTable? = null,
        graphNodeTrace: MutableList<GraphNodeTrace>? = null,
    ): MutableMap<Int, MutableList<Node>> {
        if (str.isAllHalfWidthAscii()) {
            return mutableMapOf()
        }
        fun mozcAttributesFor(leftId: Short): Int =
            mozcNodeAttributeTable?.attributesFor(leftId.toInt()) ?: MozcNodeAttributes.NONE

        val signature = conversionSignature(
            yomiTrie = yomiTrie,
            sudachiYomiTrie = sudachiYomiTrie,
            neologdYomiTrie = neologdYomiTrie,
            userDictionaryRepository = userDictionaryRepository,
            learnRepository = learnRepository,
            enableTypoCorrectionJapaneseFlick = enableTypoCorrectionJapaneseFlick,
            typoCorrectionOffsetScore = typoCorrectionOffsetScore,
            beamWidth = beamWidth,
            graphNodeDedupMode = graphNodeDedupMode,
            mozcNodeAttributeTable = mozcNodeAttributeTable,
        )
        val reusable = cachedGraph
            ?.takeIf { cache ->
                graphNodeTrace == null &&
                    cache.signature == signature &&
                    str.length == cache.input.length + 1 &&
                    str.startsWith(cache.input) &&
                    // Appending within an alphabet token changes every maximal-run node that
                    // starts in that token. The append cache cannot preserve that run.
                    str.substring((cache.input.length - 1).coerceAtLeast(0))
                        .windowed(2)
                        .none { pair ->
                            pair[0].isAsciiAlphabet() && pair[1].isAsciiAlphabet()
                        }
            }
        val reusablePrefixLength = reusable?.input?.length ?: -1
        val typoTopTokenScratch = IntArray(5)

        fun prefixSearch(
            trie: LOUDSWithTermId,
            bitVector: SuccinctBitVector,
            start: Int,
        ): List<LOUDSWithTermId.CommonPrefixSearchResult> =
            trie.commonPrefixSearchWithProgress(
                str = str,
                start = start,
                succinctBitVector = bitVector,
            ).results

        fun typoSearch(
            trie: LOUDSWithTermId,
            bitVector: SuccinctBitVector,
            start: Int,
        ): LOUDSWithTermId.TypoSearchProgress =
            trie.commonPrefixSearchWithTypoCorrectionProgress(
                str = str,
                startIndex = start,
                succinctBitVector = bitVector,
                maxResults = 98,
                maxLen = 12,
            )

        val graph: MutableMap<Int, MutableList<Node>> = if (reusable != null) {
            IncrementalGraph(reusablePrefixLength, signature).apply {
                reusable.graph.forEach { (endIndex, nodes) ->
                    if (endIndex != reusablePrefixLength + 1) {
                        put(endIndex, nodes.mapTo(mutableListOf()) { it.copyForGraphBuild() })
                    }
                }
            }
        } else {
            IncrementalGraph(-1, signature).apply { put(0, mutableListOf(BOS)) }
        }

        fun invalidateForwardDpReuse() {
            val incrementalGraph = graph as? IncrementalGraph ?: return
            incrementalGraph.forwardDpReusableThroughEndIndex = -1
        }

        graph[str.length + 1] = mutableListOf(
            Node(
                l = 0,
                r = 0,
                score = 0,
                f = 0,
                g = 0,
                tango = "EOS",
                yomiUsed = "EOS",
                len = 0,
                sPos = str.length + 1,
                mozcNodeType = MozcNodeType.EOS,
            )
        )
        for (i in str.indices) {
            currentCoroutineContext().ensureActive()
            var subStrCache: String? = null
            fun subStr(): String {
                val cached = subStrCache
                if (cached != null) return cached
                return str.substring(i).also { subStrCache = it }
            }
            var foundInAnyDictionary = false

            // 1. ユーザー辞書
            val userWords = userDictionaryRepository?.let { repository ->
                if (reusable != null && str.length == reusable.input.length + 1) {
                    repository.exactMatchesForConversion(subStr())
                } else {
                    repository.commonPrefixSearchInUserDict(subStr())
                }
            }?.filter { PosMapper.isLatticeEligible(it.posIndex) } ?: emptyList()
            if (userWords.isNotEmpty()) foundInAnyDictionary = true
            userWords.forEach { userWord ->
                val endIndex = i + userWord.reading.length
                val contextId = PosMapper.getContextIdForPos(userWord.posIndex)
                val node = Node(
                    l = contextId,
                    r = contextId,
                    score = userWord.posScore,
                    f = userWord.posScore,
                    g = userWord.posScore,
                    tango = userWord.word,
                    yomiUsed = userWord.reading,
                    len = userWord.reading.length.toShort(),
                    sPos = i,
                    mozcAttributes = mozcAttributesFor(contextId),
                    candidateSource = CandidateSource.USER_DICTIONARY,
                )
                addOrUpdateNode(graph, endIndex, node, graphNodeDedupMode, graphNodeTrace, str, "USER")
            }

            // 2. システム辞書 (通常検索)
            val commonPrefixSearchSystem = prefixSearch(
                trie = yomiTrie,
                bitVector = succinctBitVectorLBSYomi,
                start = i,
            )
            if (commonPrefixSearchSystem.isNotEmpty()) foundInAnyDictionary = true
            for (prefixResult in commonPrefixSearchSystem) {
                val yomiStr = prefixResult.yomi
                val nodeIndex = prefixResult.nodeIndex
                if (nodeIndex > 0) {
                    val termId = yomiTrie.getTermId(nodeIndex, succinctBitVectorIsLeafYomi)
                    val endIndex = i + yomiStr.length
                    if (endIndex <= reusablePrefixLength) continue
                    tokenArray.forEachDictionaryByYomiTermId(
                        termId,
                        succinctBitVectorTokenArray
                    ) { posTableIndex, wordCost, tokenNodeId ->
                        val tango = when (tokenNodeId) {
                            -2 -> yomiStr
                            -1 -> yomiStr.hiraToKata()
                            else -> tangoTrie.getLetter(
                                tokenNodeId,
                                succinctBitVector = succinctBitVectorTangoLBS
                            )
                        }
                        val leftId = tokenArray.leftIds[posTableIndex.toInt()]
                        val node = Node(
                            l = leftId,
                            r = tokenArray.rightIds[posTableIndex.toInt()],
                            score = wordCost.toInt(),
                            f = wordCost.toInt(),
                            g = wordCost.toInt(),
                            tango = tango,
                            yomiUsed = yomiStr,
                            len = yomiStr.length.toShort(),
                            sPos = i,
                            mozcAttributes = mozcAttributesFor(leftId),
                        )
                        addOrUpdateNode(graph, endIndex, node, graphNodeDedupMode, graphNodeTrace, str, "SYSTEM")
                    }
                }
            }

            // 3.n 数 (読みの数を算用数字・漢数字の語にする。NumberNodes)
            for (number in NumberNodes.wordsFrom(str, i)) {
                if (number.end <= reusablePrefixLength) continue
                val node = Node(
                    l = number.pos,
                    r = number.pos,
                    score = number.cost,
                    f = number.cost,
                    g = number.cost,
                    tango = number.surface,
                    yomiUsed = str.substring(i, number.end),
                    len = (number.end - i).toShort(),
                    sPos = i,
                    mozcAttributes = mozcAttributesFor(number.pos),
                )
                addOrUpdateNode(graph, number.end, node, graphNodeDedupMode, graphNodeTrace, str, "NUMBER")
            }

            // 3.x システム辞書 (Typo Correction Prefix)
            if (enableTypoCorrectionJapaneseFlick && subStr().length > 2) {
                val typoProgress = typoSearch(
                    trie = yomiTrie,
                    bitVector = succinctBitVectorLBSYomi,
                    start = i,
                )
                val typoPrefixResults = typoProgress.results

                // 見つかったら辞書ヒット扱いにして未知語フォールバック抑制
                if (typoPrefixResults.isNotEmpty()) foundInAnyDictionary = true

                for (typo in typoPrefixResults) {
                    // penaltyUsed==0 は通常検索と重複しやすいのでスキップ推奨
                    if (typo.penaltyUsed == 0) continue

                    val yomiStr = typo.yomi
                    val nodeIndex = typo.nodeIndex
                    if (nodeIndex <= 0) continue

                    val termId = yomiTrie.getTermId(nodeIndex, succinctBitVectorIsLeafYomi)
                    val endIndex = i + yomiStr.length
                    if (endIndex <= reusablePrefixLength) continue
                    val penalty = typoCorrectionOffsetScore * typo.penaltyUsed

                    tokenArray.forEachLowestCostDictionaryByYomiTermId(
                        nodeId = termId,
                        succinctBitVector = succinctBitVectorTokenArray,
                        scratchIndices = typoTopTokenScratch,
                    ) { posTableIndex, wordCost, tokenNodeId ->
                        val tango = when (tokenNodeId) {
                            -2 -> yomiStr
                            -1 -> yomiStr.hiraToKata()
                            else -> tangoTrie.getLetter(tokenNodeId, succinctBitVectorTangoLBS)
                        }

                        val cost = wordCost.toInt() + penalty

                        addOrUpdateNode(
                            graph,
                            endIndex,
                            Node(
                                l = tokenArray.leftIds[posTableIndex.toInt()],
                                r = tokenArray.rightIds[posTableIndex.toInt()],
                                score = cost,
                                f = cost,
                                g = cost,
                                tango = tango,
                                yomiUsed = yomiStr,
                                len = yomiStr.length.toShort(),
                                sPos = i,
                                mozcAttributes = mozcAttributesFor(
                                    tokenArray.leftIds[posTableIndex.toInt()],
                                ),
                            ),
                            graphNodeDedupMode,
                            graphNodeTrace,
                            str,
                            "SYSTEM_TYPO",
                        )
                    }
                }
            }

            // 5. SudachiDict 辞書
            if (sudachiYomiTrie != null && sudachiTangoTrie != null && sudachiTokenArray != null &&
                succinctBitVectorLBSSudachiYomi != null && succinctBitVectorSudachiTangoLBS != null &&
                succinctBitVectorSudachiTokenArray != null && succinctBitVectorIsLeafSudachiYomi != null
            ) {
                if (
                    appendExtensionDictionaryNodes(
                        str = str,
                        start = i,
                        reusablePrefixLength = reusablePrefixLength,
                        yomiTrie = sudachiYomiTrie,
                        tangoTrie = sudachiTangoTrie,
                        tokenArray = sudachiTokenArray,
                        bitVectorLbsYomi = succinctBitVectorLBSSudachiYomi,
                        bitVectorIsLeafYomi = succinctBitVectorIsLeafSudachiYomi,
                        bitVectorTokenArray = succinctBitVectorSudachiTokenArray,
                        bitVectorLbsTango = succinctBitVectorSudachiTangoLBS,
                        graph = graph,
                        graphNodeDedupMode = graphNodeDedupMode,
                        graphNodeTrace = graphNodeTrace,
                        traceSource = "SUDACHI",
                        mozcAttributesFor = ::mozcAttributesFor,
                    )
                ) {
                    foundInAnyDictionary = true
                }
            }

            // 6. Neologd辞書
            if (neologdYomiTrie != null && neologdTangoTrie != null && neologdTokenArray != null &&
                succinctBitVectorLBSneologdYomi != null && succinctBitVectorneologdTangoLBS != null &&
                succinctBitVectorneologdTokenArray != null && succinctBitVectorIsLeafneologdYomi != null
            ) {
                if (
                    appendExtensionDictionaryNodes(
                        str = str,
                        start = i,
                        reusablePrefixLength = reusablePrefixLength,
                        yomiTrie = neologdYomiTrie,
                        tangoTrie = neologdTangoTrie,
                        tokenArray = neologdTokenArray,
                        bitVectorLbsYomi = succinctBitVectorLBSneologdYomi,
                        bitVectorIsLeafYomi = succinctBitVectorIsLeafneologdYomi,
                        bitVectorTokenArray = succinctBitVectorneologdTokenArray,
                        bitVectorLbsTango = succinctBitVectorneologdTangoLBS,
                        graph = graph,
                        graphNodeDedupMode = graphNodeDedupMode,
                        graphNodeTrace = graphNodeTrace,
                        traceSource = "NEOLOGD",
                        mozcAttributesFor = ::mozcAttributesFor,
                    )
                ) {
                    foundInAnyDictionary = true
                }
            }

            // 8b. 記号の辞書
            val localSymbolYomiTrie = symbolYomiTrie
            val localSymbolTangoTrie = symbolTangoTrie
            val localSymbolTokenArray = symbolTokenArray
            val localSymbolLBSYomi = symbolSuccinctBitVectorLBSYomi
            val localSymbolIsLeaf = symbolSuccinctBitVectorIsLeafYomi
            val localSymbolTokenBitVector = symbolSuccinctBitVectorTokenArray
            val localSymbolTangoLBS = symbolSuccinctBitVectorTangoLBS
            if (
                localSymbolYomiTrie != null &&
                localSymbolTangoTrie != null &&
                localSymbolTokenArray != null &&
                localSymbolLBSYomi != null &&
                localSymbolIsLeaf != null &&
                localSymbolTokenBitVector != null &&
                localSymbolTangoLBS != null
            ) {
                val symbolPrefixSearch = prefixSearch(
                    trie = localSymbolYomiTrie,
                    bitVector = localSymbolLBSYomi,
                    start = i,
                )
                if (symbolPrefixSearch.isNotEmpty()) foundInAnyDictionary = true
                for (prefixResult in symbolPrefixSearch) {
                    val yomiStr = prefixResult.yomi
                    val nodeIndex = prefixResult.nodeIndex
                    if (nodeIndex <= 0) continue
                    val termId = localSymbolYomiTrie.getTermId(nodeIndex, localSymbolIsLeaf)
                    val endIndex = i + yomiStr.length
                    if (endIndex <= reusablePrefixLength) continue
                    localSymbolTokenArray.forEachDictionaryByYomiTermId(
                        termId,
                        localSymbolTokenBitVector,
                    ) { posTableIndex, wordCost, tokenNodeId ->
                        val tango = when (tokenNodeId) {
                            -2 -> yomiStr
                            -1 -> yomiStr.hiraToKata()
                            else -> localSymbolTangoTrie.getLetter(
                                tokenNodeId,
                                succinctBitVector = localSymbolTangoLBS,
                            )
                        }
                        val leftId = localSymbolTokenArray.leftIds[posTableIndex.toInt()]
                        val node = Node(
                            l = leftId,
                            r = localSymbolTokenArray.rightIds[posTableIndex.toInt()],
                            score = wordCost.toInt(),
                            f = wordCost.toInt(),
                            g = wordCost.toInt(),
                            tango = tango,
                            yomiUsed = yomiStr,
                            len = yomiStr.length.toShort(),
                            sPos = i,
                            mozcAttributes = mozcAttributesFor(leftId),
                        )
                        addOrUpdateNode(graph, endIndex, node, graphNodeDedupMode, graphNodeTrace, str, "SYMBOL")
                    }
                }
            }

            // 8c. 学習辞書: 既存ノード（読み・表記一致）は品詞・接続情報を保ったまま単語コストを減算し、
            // システム辞書等に存在しない未知語・複合語のみ新規ノードとしてフォールバック追加する。
            val learnedWords = learnRepository?.let { repository ->
                if (reusable != null && str.length == reusable.input.length + 1) {
                    repository.findExactMatchesForConversionWithLruRank(subStr())
                } else {
                    repository.findCommonPrefixesWithLruRank(subStr())
                }
            } ?: emptyList()
            if (learnedWords.isNotEmpty()) {
                if (
                    applyLearnedWordsAt(
                        graph = graph,
                        str = str,
                        start = i,
                        reusablePrefixLength = reusablePrefixLength,
                        learnedWords = learnedWords,
                        graphNodeDedupMode = graphNodeDedupMode,
                        graphNodeTrace = graphNodeTrace,
                        mozcAttributesFor = ::mozcAttributesFor,
                    )
                ) {
                    foundInAnyDictionary = true
                }
            }

            // An append can complete a dictionary word that did not exist in the previous
            // prefix. Remove the now-invalid unknown fallback retained by the incremental graph.
            if (foundInAnyDictionary && reusablePrefixLength >= 0) {
                val fallbackEndIndex = i + 1
                val removesStablePrefixNode =
                    fallbackEndIndex < reusablePrefixLength &&
                        graph[fallbackEndIndex].orEmpty().any {
                            it.candidateSource == CandidateSource.UNKNOWN && it.sPos == i
                        }
                if (removesStablePrefixNode) {
                    // A dictionary match completed by the appended character can invalidate an
                    // older unknown fallback. Restore the complete prefix and deliberately fall
                    // back to full DP for this uncommon transition.
                    invalidateForwardDpReuse()
                }
                graph[fallbackEndIndex]?.removeAll {
                    it.candidateSource == CandidateSource.UNKNOWN && it.sPos == i
                }
                if (graph[fallbackEndIndex]?.isEmpty() == true) {
                    graph.remove(fallbackEndIndex)
                }
            }

            // 9. Mozc-style alphabet group node / unknown fallback
            if (i < str.length) {
                val isAsciiAlphabet = str[i].isAsciiAlphabet()
                // Mozc's ImmutableConverter::AddCharacterTypeBasedNodes runs after every
                // dictionary lookup and adds a maximal same-script/form alphabet node in
                // parallel with dictionary nodes.  Our old fallback ran only when no dictionary
                // entry existed, so one-letter entries suppressed the `abc` group and the strict
                // boundary checker severed the path between letters.
                if (!isAsciiAlphabet && foundInAnyDictionary) continue
                val endExclusive = if (isAsciiAlphabet) {
                    var end = i + 1
                    while (end < str.length && str[end].isAsciiAlphabet()) end++
                    end
                } else {
                    i + 1
                }
                val yomiStr = str.substring(i, endExclusive)
                val endIndex = i + yomiStr.length
                if (endIndex <= reusablePrefixLength) {
                    continue
                }
                val wordCost = if (isAsciiAlphabet) {
                    if (yomiStr.length > 1) MOZC_MAX_WORD_COST / 2 else MOZC_MAX_WORD_COST
                } else {
                    10000
                }
                val posId = if (isAsciiAlphabet) MOZC_UNKNOWN_POS_ID else 0
                val unknownNode = Node(
                    l = posId,
                    r = posId,
                    score = wordCost,
                    f = wordCost,
                    g = wordCost,
                    tango = yomiStr, // 読みをそのまま単語とする
                    yomiUsed = yomiStr,
                    len = yomiStr.length.toShort(),
                    sPos = i,
                    mozcAttributes = mozcAttributesFor(posId),
                    candidateSource = CandidateSource.UNKNOWN,
                )
                // 未知語は重複を考慮せずそのまま追加する
                graph.computeIfAbsent(endIndex) { mutableListOf() }.add(unknownNode)
                graphNodeTrace?.add(unknownNode.toTrace(str, endIndex, "UNKNOWN", "ADDED"))
            }
        }
        cachedGraph = CachedGraph(
            input = str,
            signature = signature,
            graph = graph.deepCopyForGraphBuild(),
        )
        return graph
    }

    internal fun applyLearnedWordsAt(
        graph: MutableMap<Int, MutableList<Node>>,
        str: String,
        start: Int,
        reusablePrefixLength: Int,
        learnedWords: List<ConversionLearnedWord>,
        graphNodeDedupMode: GraphNodeDedupMode = GraphNodeDedupMode.EXISTING_BY_TANGO_L_R,
        graphNodeTrace: MutableList<GraphNodeTrace>? = null,
        mozcAttributesFor: (Short) -> Int = { MozcNodeAttributes.NONE },
    ): Boolean {
        var appliedAny = false
        learnedWords.forEach { (learnedWord, lruRank) ->
            val endIndex = start + learnedWord.input.length
            if (endIndex <= reusablePrefixLength) return@forEach
            val isIdentity = learnedWord.input == learnedWord.out
            val hasIdentityPos = isIdentity && LearnedPosPairs.hasAny(
                posPairs = learnedWord.posPairs,
                fallbackLeftId = learnedWord.leftId,
                fallbackRightId = learnedWord.rightId,
            )
            // 同一表記語（ひらがな→ひらがな）は品詞 ID が紐づいている場合のみ対象品詞ノードへ適用する。
            if (isIdentity && !hasIdentityPos) {
                return@forEach
            }
            val existingNodes = graph[endIndex]
            var matchedExisting = false
            if (existingNodes != null) {
                for (existing in existingNodes) {
                    if (
                        existing.sPos == start &&
                        existing.yomiUsed == learnedWord.input &&
                        existing.tango == learnedWord.out &&
                        existing.candidateSource != CandidateSource.UNKNOWN &&
                        (
                            !isIdentity ||
                                LearnedPosPairs.matches(
                                    posPairs = learnedWord.posPairs,
                                    fallbackLeftId = learnedWord.leftId,
                                    fallbackRightId = learnedWord.rightId,
                                    nodeLeftId = existing.l,
                                    nodeRightId = existing.r,
                                )
                            )
                    ) {
                        val effectiveRank = lruRank ?: 0
                        val boostedCost = LearnedWordCostPolicy.adjustedExistingNodeCost(
                            existingCost = existing.score,
                            lruRank = effectiveRank,
                        )
                        if (boostedCost < existing.score) {
                            existing.score = boostedCost
                            existing.f = boostedCost
                            existing.g = boostedCost
                            existing.adjustedScore = boostedCost
                            graphNodeTrace?.add(existing.toTrace(str, endIndex, "LEARN", "BOOSTED"))
                        }
                        matchedExisting = true
                    }
                }
            }
            if (matchedExisting) {
                appliedAny = true
            } else {
                // 既知語として学習された同一表記語（ひらがなを開く学習等）が、品詞不一致や拡張辞書無効化等で
                // ラティス上に一致ノードを持たない場合は未知語ノードとして補完しない。
                if (learnedWord.isKnownWord && isIdentity) {
                    return@forEach
                }
                appliedAny = true
                val leftId = learnedWord.leftId ?: 1851.toShort()
                val rightId = learnedWord.rightId ?: 1851.toShort()
                val unknownCost = LearnedWordCostPolicy.unknownWordNodeCost()
                val node = Node(
                    l = leftId,
                    r = rightId,
                    score = unknownCost,
                    f = unknownCost,
                    g = unknownCost,
                    tango = learnedWord.out,
                    yomiUsed = learnedWord.input,
                    len = learnedWord.input.length.toShort(),
                    sPos = start,
                    mozcAttributes = mozcAttributesFor(leftId),
                    candidateSource = CandidateSource.LEARNED_DICTIONARY,
                )
                addOrUpdateNode(graph, endIndex, node, graphNodeDedupMode, graphNodeTrace, str, "LEARN")
            }
        }
        return appliedAny
    }

    private fun Node.copyForGraphBuild(): Node = copy(
        f = score,
        g = score,
        prev = null,
        next = null,
        adjustedScore = score,
    )

    private fun MutableMap<Int, MutableList<Node>>.deepCopyForGraphBuild(): MutableMap<Int, MutableList<Node>> =
        LinkedHashMap<Int, MutableList<Node>>(size).also { copy ->
            forEach { (endIndex, nodes) ->
                copy[endIndex] = nodes.mapTo(mutableListOf()) { it.copyForGraphBuild() }
            }
        }

    private fun Char.isAsciiAlphabet(): Boolean = this in 'a'..'z' || this in 'A'..'Z'

    private inline fun appendExtensionDictionaryNodes(
        str: String,
        start: Int,
        reusablePrefixLength: Int,
        yomiTrie: LOUDSWithTermId,
        tangoTrie: LOUDS,
        tokenArray: TokenArray,
        bitVectorLbsYomi: SuccinctBitVector,
        bitVectorIsLeafYomi: SuccinctBitVector,
        bitVectorTokenArray: SuccinctBitVector,
        bitVectorLbsTango: SuccinctBitVector,
        graph: MutableMap<Int, MutableList<Node>>,
        graphNodeDedupMode: GraphNodeDedupMode,
        graphNodeTrace: MutableList<GraphNodeTrace>?,
        traceSource: String,
        crossinline mozcAttributesFor: (Short) -> Int,
    ): Boolean {
        val matches = yomiTrie.commonPrefixSearchWithProgress(
            str = str,
            start = start,
            succinctBitVector = bitVectorLbsYomi,
        ).results
        if (matches.isEmpty()) return false
        for (prefixResult in matches) {
            val yomiStr = prefixResult.yomi
            val nodeIndex = prefixResult.nodeIndex
            if (nodeIndex <= 0) continue
            val termId = yomiTrie.getTermId(nodeIndex, bitVectorIsLeafYomi)
            val endIndex = start + yomiStr.length
            if (endIndex <= reusablePrefixLength) continue
            tokenArray.forEachDictionaryByYomiTermId(
                termId,
                bitVectorTokenArray,
            ) { posTableIndex, wordCost, tokenNodeId ->
                val tango = when (tokenNodeId) {
                    -2 -> yomiStr
                    -1 -> yomiStr.hiraToKata()
                    else -> tangoTrie.getLetter(
                        tokenNodeId,
                        succinctBitVector = bitVectorLbsTango,
                    )
                }
                val leftId = tokenArray.leftIds[posTableIndex.toInt()]
                val node = Node(
                    l = leftId,
                    r = tokenArray.rightIds[posTableIndex.toInt()],
                    score = wordCost.toInt(),
                    f = wordCost.toInt(),
                    g = wordCost.toInt(),
                    tango = tango,
                    yomiUsed = yomiStr,
                    len = yomiStr.length.toShort(),
                    sPos = start,
                    mozcAttributes = mozcAttributesFor(leftId),
                )
                addOrUpdateNode(graph, endIndex, node, graphNodeDedupMode, graphNodeTrace, str, traceSource)
            }
        }
        return true
    }

    private fun conversionSignature(
        yomiTrie: LOUDSWithTermId,
        sudachiYomiTrie: LOUDSWithTermId?,
        neologdYomiTrie: LOUDSWithTermId?,
        userDictionaryRepository: UserDictionaryRepository?,
        learnRepository: LearnRepository?,
        enableTypoCorrectionJapaneseFlick: Boolean,
        typoCorrectionOffsetScore: Int,
        beamWidth: Int,
        graphNodeDedupMode: GraphNodeDedupMode,
        mozcNodeAttributeTable: MozcNodeAttributeTable?,
    ): Int {
        var result = System.identityHashCode(yomiTrie)
        result = 31 * result + System.identityHashCode(sudachiYomiTrie)
        result = 31 * result + System.identityHashCode(neologdYomiTrie)
        result = 31 * result + System.identityHashCode(symbolYomiTrie)
        result = 31 * result + System.identityHashCode(userDictionaryRepository)
        result = 31 * result + (userDictionaryRepository?.conversionRevision?.hashCode() ?: 0)
        result = 31 * result + System.identityHashCode(learnRepository)
        result = 31 * result + (learnRepository?.conversionRevision?.hashCode() ?: 0)
        result = 31 * result + enableTypoCorrectionJapaneseFlick.hashCode()
        result = 31 * result + typoCorrectionOffsetScore
        result = 31 * result + beamWidth
        result = 31 * result + graphNodeDedupMode.hashCode()
        result = 31 * result + System.identityHashCode(mozcNodeAttributeTable)
        return result
    }

    companion object {
        // app/src/main/assets/id.def: 名詞,サ変接続,*,*,*,*,*
        private const val MOZC_UNKNOWN_POS_ID: Short = 1841
        private const val MOZC_MAX_WORD_COST = 32767

        internal fun containsExactWordInDictionary(
            reading: String,
            surface: String,
            yomiTrie: LOUDSWithTermId,
            tangoTrie: LOUDS,
            tokenArray: TokenArray,
            bitVectorLbsYomi: SuccinctBitVector,
            bitVectorIsLeafYomi: SuccinctBitVector,
            bitVectorTokenArray: SuccinctBitVector,
            bitVectorLbsTango: SuccinctBitVector,
        ): Boolean {
            if (reading.isEmpty() || surface.isEmpty()) return false
            val exactMatch = yomiTrie.commonPrefixSearchWithProgress(
                str = reading,
                start = 0,
                succinctBitVector = bitVectorLbsYomi,
            ).results.lastOrNull { it.yomi.length == reading.length } ?: return false
            val nodeIndex = exactMatch.nodeIndex
            if (nodeIndex <= 0) return false
            val termId = yomiTrie.getTermId(nodeIndex, bitVectorIsLeafYomi)
            var found = false
            tokenArray.forEachDictionaryByYomiTermId(
                termId,
                bitVectorTokenArray,
            ) { _, _, tokenNodeId ->
                if (found) return@forEachDictionaryByYomiTermId
                val tango = when (tokenNodeId) {
                    -2 -> reading
                    -1 -> reading.hiraToKata()
                    else -> tangoTrie.getLetter(
                        tokenNodeId,
                        succinctBitVector = bitVectorLbsTango,
                    )
                }
                if (tango == surface) {
                    found = true
                }
            }
            return found
        }

        internal fun containsExactNumberWord(reading: String, surface: String): Boolean {
            if (reading.isEmpty() || surface.isEmpty()) return false
            return NumberNodes.wordsFrom(reading, 0).any {
                it.end == reading.length && it.surface == surface
            }
        }
    }
}
