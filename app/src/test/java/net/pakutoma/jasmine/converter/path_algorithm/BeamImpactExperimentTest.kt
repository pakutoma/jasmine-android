package net.pakutoma.jasmine.converter.path_algorithm

import net.pakutoma.jasmine.converter.candidate.Candidate
import net.pakutoma.jasmine.converter.engine.KanaKanjiEngine
import net.pakutoma.jasmine.converter.TestEngineFactory
import net.pakutoma.jasmine.repository.LearnRepository
import net.pakutoma.jasmine.repository.UserDictionaryRepository
import kotlinx.coroutines.runBlocking
import org.junit.BeforeClass
import org.junit.Test
import org.mockito.kotlin.mock

/**
 * 変換品質調査用の計測テスト(アサートはしない/結果を標準出力する)。
 *
 * ビーム剪定 (forwardDp の beamWidth) が lattice n-best の正解到達性へ
 * 与える影響を、実辞書 (assets) を使って計測する。
 */
class BeamImpactExperimentTest {

    data class Row(
        val reading: String,
        val expected: String,
        val beam: Int,
        val top1: String,
        val expectedRank: Int, // 1-based, 0 = not in full-length candidates
        val fullLengthCount: Int,
    )

    @Test
    fun measureBeamImpact() = runBlocking {
        val sentences = listOf(
            "きょうはいいてんきですね" to "今日はいい天気ですね",
            "しょくどうでめしをたべる" to "食堂で飯を食べる",
            "けいざいがふあんていだ" to "経済が不安定だ",
            "みんなのちしきをまとめる" to "皆の知識をまとめる",
            "よやくはもういっぱいだ" to "予約はもう一杯だ",
            "ぜんいんしゅうごう" to "全員集合",
            "かんせんがうたがわれる" to "感染が疑われる",
            "とうきょうえきでおりる" to "東京駅で降りる",
            "しゃかいほしょうせいど" to "社会保障制度",
            "にほんのけいざいはふきょうだ" to "日本の経済は不況だ",
            "じむしょにでんわをかける" to "事務所に電話をかける",
            "こおりがとけてなつがきた" to "氷が溶けて夏が来た",
        )
        val rows = mutableListOf<Row>()
        for (beam in listOf(20, 100)) {
            for ((reading, expected) in sentences) {
                val candidates = engine.getCandidatesOriginal(
                    input = reading,
                    n = 16,
                    userDictionaryRepository = mock(),
                    learnRepository = mock(),
                    typoCorrectionOffsetScore = 3000,
                    beamWidth = beam,
                )
                val fullLength = candidates.filter { it.length.toInt() == reading.length }
                val rank = fullLength.indexOfFirst { it.string == expected } + 1
                rows += Row(
                    reading = reading,
                    expected = expected,
                    beam = beam,
                    top1 = fullLength.firstOrNull()?.string ?: "",
                    expectedRank = rank,
                    fullLengthCount = fullLength.size,
                )
            }
        }
        println()
        println("=== beam impact experiment ===")
        println("reading | expected | beam | top1 | expectedRank | fullLengthCount")
        rows.forEach {
            println(
                "${it.reading} | ${it.expected} | ${it.beam} | ${it.top1} | " +
                    "${if (it.expectedRank == 0) "MISS" else it.expectedRank} | ${it.fullLengthCount}",
            )
        }
        val beam20 = rows.filter { it.beam == 20 }
        val beam100 = rows.filter { it.beam == 100 }
        val top1Diff = sentences.count { (reading, _) ->
            beam20.first { it.reading == reading }.top1 != beam100.first { it.reading == reading }.top1
        }
        val miss20 = beam20.count { it.expectedRank == 0 }
        val miss100 = beam100.count { it.expectedRank == 0 }
        println("=== summary: top1 differs beam20 vs beam100 = $top1Diff/${sentences.size}, expected MISS beam20 = $miss20, beam100 = $miss100 ===")
    }

    companion object {
        private lateinit var engine: KanaKanjiEngine

        @JvmStatic
        @BeforeClass
        fun setUpEngine() {
            engine = TestEngineFactory.create()
        }
    }
}
