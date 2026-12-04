package net.pakutoma.jasmine.converter.jasmine_conversion

import net.pakutoma.jasmine.Louds.with_term_id.LOUDSWithTermId
import net.pakutoma.jasmine.converter.bitset.SuccinctBitVector
import net.pakutoma.jasmine.converter.engine.KanaKanjiEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.ObjectInputStream
import kotlin.math.ln1p

class JasmineCompletionRerankerTest {

    private fun assetDir(): File {
        val candidates = listOf(
            File("src/main/assets/${JasmineCompletionReranker.ASSET_DIR}"),
            File("app/src/main/assets/${JasmineCompletionReranker.ASSET_DIR}"),
        )
        return candidates.first { it.isDirectory }
    }

    private fun openBundledReranker(): JasmineCompletionReranker {
        val dir = assetDir()
        val selection = File(dir, "selection.json")
        return JasmineCompletionReranker.openFromStreams(
            selectionStream = selection.inputStream(),
            openModelStream = { name -> File(dir, name).inputStream() },
        )
    }

    @Test
    fun bundledSelectionAndModelLoadWithVerifiedSha256() {
        val reranker = openBundledReranker()

        assertEquals(0.625, reranker.exactBias, 0.0)
        assertFalse(reranker.reserveTop3Exact)
        assertEquals(3, reranker.minInputLength)
    }

    @Test(expected = IOException::class)
    fun openFromStreamsRejectsSha256Mismatch() {
        val dir = assetDir()
        val selection = File(dir, "selection.json")
        JasmineCompletionReranker.openFromStreams(
            selectionStream = selection.inputStream(),
            openModelStream = { ByteArrayInputStream("corrupted-model".toByteArray(Charsets.UTF_8)) },
        )
    }

    @Test
    fun lightGbmModelStreamConstructorMatchesFileConstructorBitForBit() {
        val modelFile = File(assetDir(), "completion-e0129a8a7288.txt")
        val fromFile = LightGbmModel(modelFile)
        val fromStream = modelFile.inputStream().use { LightGbmModel(it) }

        assertEquals(fromFile.treeCount, fromStream.treeCount)
        assertEquals(fromFile.featureNames, fromStream.featureNames)

        val sample = doubleArrayOf(
            1.0, Double.NaN, 4.0, 1.0, 8.5, 4.2, 2.1, 6.0,
            0.0, 4200.0, 1050.0, 800.0, 0.0, 5.0, -4.3, -2.1, 1.0, 0.0,
        )
        assertEquals(
            java.lang.Double.doubleToRawLongBits(fromFile.rawScore(sample)),
            java.lang.Double.doubleToRawLongBits(fromStream.rawScore(sample)),
        )
    }

    @Test
    fun computeExactPathCostIncludesBosTransitionWordCostsAndEosTransition() {
        val path = JasmineConversionDraftConverter.ConversionPath(
            surface = "東京都",
            words = listOf(
                JasmineConversionDraftConverter.Word(0, 4, "東京", lid = 10, rid = 20, cost = 1000),
                JasmineConversionDraftConverter.Word(4, 1, "都", lid = 30, rid = 40, cost = 500),
            ),
        )
        val connection: (Int, Int) -> Int = { prevRid, nextLid -> prevRid * 10 + nextLid }

        // (0*10+10) + 1000 + (20*10+30) + 500 + (40*10+0) = 10 + 1000 + 230 + 500 + 400 = 2140
        assertEquals(2140, JasmineCompletionReranker.computeExactPathCost(path, connection))
    }

    @Test
    fun shortInputExcludesCompletionsAndPreservesExactCandidates() {
        val reranker = openBundledReranker()
        val exact = listOf(
            JasmineConversionDraftConverter.ConversionPath(
                surface = "今日",
                words = listOf(JasmineConversionDraftConverter.Word(0, 2, "今日", 1, 1, 2000)),
            ),
            JasmineConversionDraftConverter.ConversionPath(
                surface = "京",
                words = listOf(JasmineConversionDraftConverter.Word(0, 2, "京", 1, 1, 3500)),
            ),
        )
        val completions = listOf(
            KanaKanjiEngine.SystemCompletionHit("京都", "きょうと", 2100),
            KanaKanjiEngine.SystemCompletionHit("兄弟", "きょうだい", 2500),
        )
        val stats = mapStats(
            "今日" to Triple(100_000L, 500L, 10L),
            "京" to Triple(10_000L, 50L, 0L),
            "京都" to Triple(80_000L, 400L, 5L),
        )

        val ranked = reranker.rankWithStatsContext(
            statsContext = stats,
            connection = { _, _ -> 100 },
            left = "",
            reading = "きょ",
            exactPaths = exact,
            completions = completions,
        )

        assertEquals(2, ranked.size)
        assertTrue(ranked.all { it.exactPath != null })
        assertTrue(ranked.none { it.surface == "京都" || it.surface == "兄弟" })
    }

    @Test
    fun bundledModelReranksCompletionCandidateAndDeduplicatesOverlappingSurface() {
        val reranker = openBundledReranker()
        val exact = listOf(
            JasmineConversionDraftConverter.ConversionPath(
                surface = "とうきょ",
                words = listOf(JasmineConversionDraftConverter.Word(0, 4, "とうきょ", 1, 1, 9000)),
            ),
            JasmineConversionDraftConverter.ConversionPath(
                surface = "東京",
                words = listOf(JasmineConversionDraftConverter.Word(0, 4, "東京", 1, 1, 9500)),
            ),
        )
        val completions = listOf(
            KanaKanjiEngine.SystemCompletionHit("東京", "とうきょう", 2200, leftId = 12, rightId = 12),
            KanaKanjiEngine.SystemCompletionHit("東京都", "とうきょうと", 2600, leftId = 13, rightId = 13),
        )
        val stats = mapStats(
            "とうきょ" to Triple(0L, 0L, 0L),
            "東京" to Triple(500_000L, 10_000L, 500L),
            "東京都" to Triple(200_000L, 4_000L, 200L),
        )

        val ranked = reranker.rankWithStatsContext(
            statsContext = stats,
            connection = { _, _ -> 100 },
            left = "明日は",
            reading = "とうきょ",
            exactPaths = exact,
            completions = completions,
        )

        assertEquals(3, ranked.size)
        assertEquals(3, ranked.map { it.surface }.toSet().size)
        assertTrue(ranked.all { it.score.isFinite() })

        val overlapped = ranked.first { it.surface == "東京" }
        assertNotNull(overlapped.exactPath)
        assertNotNull(overlapped.completionHit)

        val completionOnly = ranked.first { it.surface == "東京都" }
        assertNull(completionOnly.exactPath)
        assertEquals("とうきょうと", completionOnly.completionHit?.reading)
    }

    @Test
    fun predictiveSearchWithNodeIndexMatchesDepthBoundedPredictiveSearchAndNodeIndices() {
        val assetsRoot = assetDir().parentFile!!
        val yomiFile = File(assetsRoot, "symbol/yomi_symbol.dat")
        val yomiTrie = ObjectInputStream(BufferedInputStream(yomiFile.inputStream())).use {
            LOUDSWithTermId().readExternalNotCompress(it)
        }
        val sbv = SuccinctBitVector(yomiTrie.LBS)

        val prefix = "やじる"
        val bounded = yomiTrie.predictiveSearchWithNodeIndex(
            prefix = prefix,
            succinctBitVector = sbv,
            minExtraLength = 1,
            maxExtraLength = 3,
        )
        val expectedReadings = yomiTrie.predictiveSearch(prefix, sbv)
            .filter { it.length in (prefix.length + 1)..(prefix.length + 3) }

        assertTrue("Expected at least one bounded match for '$prefix'", expectedReadings.isNotEmpty())
        assertEquals(expectedReadings, bounded.map { it.yomi })
        for (item in bounded) {
            assertEquals(
                yomiTrie.getNodeIndex(item.yomi, sbv),
                item.nodeIndex,
            )
        }
    }

    private fun mapStats(
        vararg entries: Pair<String, Triple<Long, Long, Long>>,
    ): JasmineCompletionReranker.StatsContext {
        val map = entries.toMap()
        return object : JasmineCompletionReranker.StatsContext {
            override fun wordFeatures(surface: String, out: DoubleArray) {
                val (uni, bi, tri) = map[surface] ?: Triple(0L, 0L, 0L)
                out[6] = ln1p(uni.toDouble())
                out[7] = ln1p(bi.toDouble())
                out[8] = ln1p(tri.toDouble())
                out[9] = 0.0
                out[10] = 0.0
                out[11] = 0.0
            }
        }
    }
}
