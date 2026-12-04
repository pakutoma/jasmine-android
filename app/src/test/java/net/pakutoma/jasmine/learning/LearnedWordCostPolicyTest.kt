package net.pakutoma.jasmine.learning

import net.pakutoma.jasmine.converter.graph.GraphBuilder
import net.pakutoma.jasmine.graph.CandidateSource
import net.pakutoma.jasmine.graph.Node
import net.pakutoma.jasmine.learning.database.LearnDao
import net.pakutoma.jasmine.learning.database.LearnEntity
import net.pakutoma.jasmine.repository.ConversionLearnedWord
import net.pakutoma.jasmine.setting_activity.ui.user_dictionary.UserDictionaryViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnedWordCostPolicyTest {

    @Test
    fun costBonusDecaysLinearlyAcrossKnownPoolCapacityToZero() {
        assertEquals(LearnDao.DEFAULT_MAX_KNOWN_LEARN_ENTRIES, LearnedWordCostPolicy.KNOWN_POOL_CAPACITY)
        assertEquals(500, LearnedWordCostPolicy.KNOWN_POOL_CAPACITY)

        val rank0 = LearnedWordCostPolicy.costBonus(lruRank = 0)
        val rank125 = LearnedWordCostPolicy.costBonus(lruRank = 125)
        val rank250 = LearnedWordCostPolicy.costBonus(lruRank = 250)
        val rank499 = LearnedWordCostPolicy.costBonus(lruRank = 499)
        val rank500 = LearnedWordCostPolicy.costBonus(lruRank = 500)
        val rank1000 = LearnedWordCostPolicy.costBonus(lruRank = 1000)

        assertEquals(LearnedWordCostPolicy.MAX_COST_BONUS, rank0)
        assertEquals(1500, rank125)
        assertEquals(1000, rank250)
        assertEquals(4, rank499)
        assertEquals(0, rank500)
        assertEquals(0, rank1000)
        // 負の順位は 0 位扱い
        assertEquals(rank0, LearnedWordCostPolicy.costBonus(lruRank = -1))
    }

    @Test
    fun unknownWordNodeCostIsConstantAndSlightlyHigherThanUserDictionaryDefault() {
        assertEquals(LearnedWordCostPolicy.UNKNOWN_WORD_COST, LearnedWordCostPolicy.unknownWordNodeCost())
        assertTrue(LearnedWordCostPolicy.UNKNOWN_WORD_COST > UserDictionaryViewModel.DEFAULT_SCORE)
    }

    @Test
    fun adjustedExistingNodeCostClampsAtMinimum() {
        assertEquals(
            LearnedWordCostPolicy.MIN_ADJUSTED_WORD_COST,
            LearnedWordCostPolicy.adjustedExistingNodeCost(existingCost = 1000, lruRank = 0),
        )
    }

    @Test
    fun graphBuilderBoostsExistingSystemNodeInPlacePreservingPosAndSource() {
        val builder = GraphBuilder()
        val systemNode = Node(
            l = 123.toShort(),
            r = 456.toShort(),
            score = 5000,
            f = 5000,
            g = 5000,
            tango = "貴社",
            len = 3.toShort(),
            yomiUsed = "きしゃ",
            sPos = 0,
            candidateSource = CandidateSource.SYSTEM,
        )
        val graph = mutableMapOf<Int, MutableList<Node>>(
            3 to mutableListOf(systemNode),
        )
        val learnedEntry = LearnEntity(
            input = "きしゃ",
            out = "貴社",
            score = 0, // 旧データで score=0 が入っていても安全に上限付き減算になること
            leftId = 1851.toShort(),
            rightId = 1851.toShort(),
            isKnownWord = true,
        )

        val applied = builder.applyLearnedWordsAt(
            graph = graph,
            str = "きしゃ",
            start = 0,
            reusablePrefixLength = -1,
            learnedWords = listOf(ConversionLearnedWord(learnedEntry, lruRank = 0)),
        )

        assertTrue(applied)
        assertEquals(1, graph.getValue(3).size)
        val boosted = graph.getValue(3).single()
        assertEquals(123.toShort(), boosted.l)
        assertEquals(456.toShort(), boosted.r)
        assertEquals(CandidateSource.SYSTEM, boosted.candidateSource)
        assertEquals(5000 - LearnedWordCostPolicy.MAX_COST_BONUS, boosted.score)
        assertEquals(boosted.score, boosted.adjustedScore)
    }

    @Test
    fun graphBuilderAppliesLinearlyStrongerBoostToMoreRecentKnownLruRank() {
        val builder = GraphBuilder()
        val recentNode = Node(
            l = 10.toShort(),
            r = 10.toShort(),
            score = 5000,
            f = 5000,
            g = 5000,
            tango = "貴社",
            len = 3.toShort(),
            yomiUsed = "きしゃ",
            sPos = 0,
            candidateSource = CandidateSource.SYSTEM,
        )
        val midNode = recentNode.copy(tango = "記者")
        val expiredNode = recentNode.copy(tango = "汽車")
        val graph = mutableMapOf<Int, MutableList<Node>>(
            3 to mutableListOf(recentNode, midNode, expiredNode),
        )

        builder.applyLearnedWordsAt(
            graph = graph,
            str = "きしゃ",
            start = 0,
            reusablePrefixLength = -1,
            learnedWords = listOf(
                ConversionLearnedWord(LearnEntity(input = "きしゃ", out = "貴社", isKnownWord = true), lruRank = 0),
                ConversionLearnedWord(LearnEntity(input = "きしゃ", out = "記者", isKnownWord = true), lruRank = 250),
                ConversionLearnedWord(LearnEntity(input = "きしゃ", out = "汽車", isKnownWord = true), lruRank = 500),
            ),
        )

        assertEquals(3000, recentNode.score)
        assertEquals(4000, midNode.score)
        assertEquals(5000, expiredNode.score)
    }

    @Test
    fun graphBuilderAddsConstantCostNodeForUnknownWordWithDefaultPosFallback() {
        val builder = GraphBuilder()
        val graph = mutableMapOf<Int, MutableList<Node>>()
        val learnedPhrase = LearnEntity(
            input = "しうんすみか",
            out = "紫雲清夏",
            score = 0,
            leftId = null,
            rightId = null,
            isPhrase = true,
            isKnownWord = false,
        )

        val applied = builder.applyLearnedWordsAt(
            graph = graph,
            str = "しうんすみか",
            start = 0,
            reusablePrefixLength = -1,
            learnedWords = listOf(ConversionLearnedWord(learnedPhrase, lruRank = null)),
        )

        assertTrue(applied)
        val added = graph.getValue(6).single()
        assertEquals("紫雲清夏", added.tango)
        assertEquals("しうんすみか", added.yomiUsed)
        assertEquals(1851.toShort(), added.l)
        assertEquals(1851.toShort(), added.r)
        assertEquals(CandidateSource.LEARNED_DICTIONARY, added.candidateSource)
        assertEquals(LearnedWordCostPolicy.UNKNOWN_WORD_COST, added.score)
    }

    @Test
    fun graphBuilderReconcilesDbClassificationMismatchWithoutDuplicateNodes() {
        val builder = GraphBuilder()

        // ケース 1: DB 上は未知語 (isKnownWord=false, lruRank=null) だが、拡張辞書有効化等で実行時に既存ノードが存在する
        val existingNode = Node(
            l = 77.toShort(),
            r = 88.toShort(),
            score = 5200,
            f = 5200,
            g = 5200,
            tango = "拡張語",
            len = 5.toShort(),
            yomiUsed = "かくちょうご",
            sPos = 0,
            candidateSource = CandidateSource.SYSTEM,
        )
        val graphWithExisting = mutableMapOf<Int, MutableList<Node>>(
            6 to mutableListOf(existingNode),
        )
        builder.applyLearnedWordsAt(
            graph = graphWithExisting,
            str = "かくちょうご",
            start = 0,
            reusablePrefixLength = -1,
            learnedWords = listOf(
                ConversionLearnedWord(
                    entity = LearnEntity(input = "かくちょうご", out = "拡張語", isKnownWord = false),
                    lruRank = null,
                )
            ),
        )
        assertEquals(1, graphWithExisting.getValue(6).size)
        assertEquals(5200 - LearnedWordCostPolicy.MAX_COST_BONUS, existingNode.score)

        // ケース 2: DB 上は既知語 (isKnownWord=true, lruRank=10) だが、拡張辞書無効化等で実行時に既存ノードが存在しない
        val emptyGraph = mutableMapOf<Int, MutableList<Node>>()
        builder.applyLearnedWordsAt(
            graph = emptyGraph,
            str = "かくちょうご",
            start = 0,
            reusablePrefixLength = -1,
            learnedWords = listOf(
                ConversionLearnedWord(
                    entity = LearnEntity(
                        input = "かくちょうご",
                        out = "拡張語",
                        leftId = 77.toShort(),
                        rightId = 88.toShort(),
                        isKnownWord = true,
                    ),
                    lruRank = 10,
                )
            ),
        )
        val added = emptyGraph.getValue(6).single()
        assertEquals(LearnedWordCostPolicy.UNKNOWN_WORD_COST, added.score)
        assertEquals(77.toShort(), added.l)
        assertEquals(88.toShort(), added.r)
        assertEquals(CandidateSource.LEARNED_DICTIONARY, added.candidateSource)

        // ケース 3: DB 上は既知語かつ同一表記（ひらがなを開く学習）だが実行時に既存ノードが存在しない場合は
        // 未知語ノードとして追加しない（品詞崩壊・過剰ひらがな化防止）
        val emptyIdentityGraph = mutableMapOf<Int, MutableList<Node>>()
        val appliedIdentity = builder.applyLearnedWordsAt(
            graph = emptyIdentityGraph,
            str = "ありがとう",
            start = 0,
            reusablePrefixLength = -1,
            learnedWords = listOf(
                ConversionLearnedWord(
                    entity = LearnEntity(
                        input = "ありがとう",
                        out = "ありがとう",
                        leftId = 77.toShort(),
                        rightId = 88.toShort(),
                        isKnownWord = true,
                    ),
                    lruRank = 0,
                )
            ),
        )
        assertFalse(appliedIdentity)
        assertTrue(emptyIdentityGraph.isEmpty())
    }

    @Test
    fun graphBuilderBoostsIdentityHiraganaOnlyForMatchingPosPairs() {
        val builder = GraphBuilder()
        val adjectiveStemNode = Node(
            l = 10.toShort(),
            r = 10.toShort(),
            score = 5000,
            f = 5000,
            g = 5000,
            tango = "い",
            len = 1.toShort(),
            yomiUsed = "い",
            sPos = 0,
            candidateSource = CandidateSource.SYSTEM,
        )
        val verbStemNode = adjectiveStemNode.copy(l = 20.toShort(), r = 20.toShort())
        val unrelatedSuffixNode = adjectiveStemNode.copy(l = 30.toShort(), r = 30.toShort())
        val graph = mutableMapOf<Int, MutableList<Node>>(
            1 to mutableListOf(adjectiveStemNode, verbStemNode, unrelatedSuffixNode),
        )

        val applied = builder.applyLearnedWordsAt(
            graph = graph,
            str = "い",
            start = 0,
            reusablePrefixLength = -1,
            learnedWords = listOf(
                ConversionLearnedWord(
                    entity = LearnEntity(
                        input = "い",
                        out = "い",
                        leftId = 20.toShort(),
                        rightId = 20.toShort(),
                        posPairs = "10:10,20:20",
                        isKnownWord = true,
                    ),
                    lruRank = 0,
                )
            ),
        )

        assertTrue(applied)
        assertEquals(3, graph.getValue(1).size)
        assertEquals(5000 - LearnedWordCostPolicy.MAX_COST_BONUS, adjectiveStemNode.score)
        assertEquals(5000 - LearnedWordCostPolicy.MAX_COST_BONUS, verbStemNode.score)
        assertEquals(5000, unrelatedSuffixNode.score)

        // 品詞 ID が付いていない同一表記エントリは一切ブースト・追加しない
        val noPosNode = adjectiveStemNode.copy(score = 5000, f = 5000, g = 5000, adjustedScore = 5000)
        val noPosGraph = mutableMapOf<Int, MutableList<Node>>(1 to mutableListOf(noPosNode))
        val appliedNoPos = builder.applyLearnedWordsAt(
            graph = noPosGraph,
            str = "い",
            start = 0,
            reusablePrefixLength = -1,
            learnedWords = listOf(
                ConversionLearnedWord(
                    entity = LearnEntity(
                        input = "い",
                        out = "い",
                        leftId = null,
                        rightId = null,
                        posPairs = null,
                        isKnownWord = true,
                    ),
                    lruRank = 0,
                )
            ),
        )
        assertFalse(appliedNoPos)
        assertEquals(5000, noPosNode.score)
        assertEquals(1, noPosGraph.getValue(1).size)
    }

    @Test
    fun graphBuilderSkipsAlreadyReusedPrefixEndIndexToAvoidDoubleDiscount() {
        val builder = GraphBuilder()
        val existingNode = Node(
            l = 100.toShort(),
            r = 100.toShort(),
            score = 4200,
            f = 4200,
            g = 4200,
            tango = "貴社",
            len = 3.toShort(),
            yomiUsed = "きしゃ",
            sPos = 0,
            candidateSource = CandidateSource.SYSTEM,
        )
        val graph = mutableMapOf<Int, MutableList<Node>>(
            3 to mutableListOf(existingNode),
        )
        val learnedEntry = LearnEntity(
            input = "きしゃ",
            out = "貴社",
            isKnownWord = true,
        )

        builder.applyLearnedWordsAt(
            graph = graph,
            str = "きしゃの",
            start = 0,
            reusablePrefixLength = 3,
            learnedWords = listOf(ConversionLearnedWord(learnedEntry, lruRank = 0)),
        )

        assertEquals(4200, existingNode.score)
    }

    @Test
    fun containsExactNumberWordMatchesOnlyFullReadingNumberSurfaces() {
        assertTrue(GraphBuilder.containsExactNumberWord("にせんじゅうご", "2015"))
        assertTrue(GraphBuilder.containsExactNumberWord("にせんじゅうご", "二千十五"))
        assertFalse(GraphBuilder.containsExactNumberWord("にせんじゅうご", "20"))
        assertFalse(GraphBuilder.containsExactNumberWord("しうんすみか", "紫雲清夏"))
    }
}
