package net.pakutoma.jasmine.converter.graph

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NumberNodesTest {
    private fun surfaces(s: String, start: Int = 0, end: Int = s.length): Set<String> =
        NumberNodes.wordsFrom(s, start).filter { it.end == end }.mapTo(HashSet()) { it.surface }

    @Test
    fun wholeNumbers() {
        assertEquals(setOf("2015", "二千十五"), surfaces("にせんじゅうご"))
        assertEquals(setOf("9700", "九千七百"), surfaces("きゅうせんななひゃく"))
        assertEquals(setOf("1万2000", "12000", "一万二千"), surfaces("いちまんにせん"))
        assertEquals(setOf("3億", "三億"), surfaces("さんおく"))
        assertEquals(setOf("14", "十四"), surfaces("じゅうよん"))
        assertEquals(setOf("800", "八百"), surfaces("はっぴゃく"))
        assertEquals(setOf("0", "〇"), surfaces("ぜろ"))
    }

    @Test
    fun spansInsideSentence() {
        // 「はっ」+「ぷん」、「く」+「ねん」: 数の区間だけが語になる
        assertEquals(setOf("8", "八"), surfaces("はっぷん", end = 2))
        assertEquals(setOf("9", "九"), surfaces("くねん", end = 1))
        assertEquals(setOf("59", "五十九"), surfaces("ぜんごじゅうきゅうぎょう", start = 2, end = 9))
        // 途中の切れ目でも出す
        assertEquals(setOf("2000", "二千"), surfaces("にせんじゅうご", end = 3))
        assertEquals(setOf("2", "二"), surfaces("にせんじゅうご", end = 1))
        assertEquals(setOf("2010", "二千十"), surfaces("にせんじゅうご", end = 6))
    }

    @Test
    fun japaneseNumeralGrammarRestrictions() {
        assertTrue(surfaces("くじゅう").isEmpty()) // 「く」は最後だけ
        assertTrue(surfaces("しひゃく").isEmpty()) // 「し」は最後か「じゅう」の前だけ
        assertEquals(setOf("40", "四十"), surfaces("しじゅう"))
        assertTrue(NumberNodes.wordsFrom("にん", 0).isEmpty()) // 人
        assertTrue(NumberNodes.wordsFrom("まん", 0).isEmpty())
        assertTrue(surfaces("いちさん").isEmpty())
        assertEquals(setOf("2", "二"), surfaces("にちょうめ", end = 1))
        assertFalse(NumberNodes.wordsFrom("にちょうめ", 0).any { it.end > 1 })
        assertEquals(setOf("2兆", "二兆"), surfaces("にちょう"))
        assertFalse(NumberNodes.wordsFrom("にちょう", 0).any { it.end == 1 })
        assertEquals(setOf("12兆", "十二兆"), surfaces("じゅうにちょう"))
        assertEquals(setOf("12", "十二"), surfaces("じゅうにちょうめ", end = 4))
        assertFalse(NumberNodes.wordsFrom("じゅうにちょうめ", 0).any { it.end > 4 })
        assertEquals(setOf("1京2兆", "一京二兆"), surfaces("いちけいにちょう"))

        // 「し」の後ろは「じゅう」のみ可（「しじゅー」「しじゅっ」は不可）
        assertTrue(surfaces("しじゅー").isEmpty())
        assertTrue(surfaces("しじゅっ").isEmpty())

        // 「じゅう」「じゅー」+「かい」は「重解」「十戒」等との衝突を避けるため抑止する（「じゅっかい」は可）
        assertTrue(NumberNodes.wordsFrom("じゅうかい", 0).isEmpty())
        assertTrue(NumberNodes.wordsFrom("じゅーかい", 0).isEmpty())
        assertTrue(surfaces("にじゅうかい", end = 4).isEmpty())
        assertTrue(surfaces("ひゃくじゅうかい", end = 6).isEmpty())
        assertEquals(setOf("10", "十"), surfaces("じゅっかい", end = 3))
        assertEquals(setOf("20", "二十"), surfaces("にじゅっかい", end = 4))

        // 同一桁内では最長一致を優先し、「よん」で「よ」、「しち」で「し」を重複出力しない
        assertFalse(NumberNodes.wordsFrom("よん", 0).any { it.end == 1 })
        assertFalse(NumberNodes.wordsFrom("よんじゅう", 0).any { it.end == 1 })
        assertFalse(NumberNodes.wordsFrom("しち", 0).any { it.end == 1 })
        assertFalse(NumberNodes.wordsFrom("しちょう", 0).any { it.end == 1 })
    }

    @Test
    fun stopWordsPreventFalseNumberMatchesAtStartAndMidSpan() {
        val stopWords = listOf(
            "にぎり", "にち", "にん",
            "しーしー", "しーと", "しーべると", "しあい", "しき", "しつ", "しな", "しゃ",
            "しゅ", "しょう", "しょく", "しりんぐ", "しん",
            "よう",
            "ごう",
            "くだり", "くち", "くみ", "くらす", "くろーな",
            "せんち", "せんと",
            "おくたーぶ",
            "ちょうめ",
        )
        // 先頭が STOP ワードの場合は数詞を生成しない
        for (w in stopWords) {
            assertTrue("Expected empty for stop word '$w'", NumberNodes.wordsFrom(w, 0).isEmpty())
        }

        // 数詞の直後に STOP ワードが続く場合はそこで打ち切る
        assertEquals(setOf("10", "十"), surfaces("じゅうにち", end = 3))
        assertFalse(NumberNodes.wordsFrom("じゅうにち", 0).any { it.end > 3 })

        assertEquals(setOf("50", "五十"), surfaces("ごじゅうごう", end = 4))
        assertFalse(NumberNodes.wordsFrom("ごじゅうごう", 0).any { it.end > 4 })

        assertEquals(setOf("10", "十"), surfaces("じゅうくみ", end = 3))
        assertFalse(NumberNodes.wordsFrom("じゅうくみ", 0).any { it.end > 3 })

        assertEquals(setOf("2", "二"), surfaces("にせんち", end = 1))
        assertFalse(NumberNodes.wordsFrom("にせんち", 0).any { it.end > 1 })

        assertEquals(setOf("5", "五"), surfaces("ごせんと", end = 1))
        assertFalse(NumberNodes.wordsFrom("ごせんと", 0).any { it.end > 1 })

        assertEquals(setOf("1", "一"), surfaces("いちおくたーぶ", end = 2))
        assertFalse(NumberNodes.wordsFrom("いちおくたーぶ", 0).any { it.end > 2 })

        assertEquals(setOf("2", "二"), surfaces("にちょうめ", end = 1))
        assertFalse(NumberNodes.wordsFrom("にちょうめ", 0).any { it.end > 1 })

        assertEquals(setOf("2", "二"), surfaces("にちゃん", end = 1))
        assertFalse(NumberNodes.wordsFrom("にちゃん", 0).any { it.end > 1 })

        assertEquals(setOf("3", "三"), surfaces("さんちーむ", end = 2))
        assertFalse(NumberNodes.wordsFrom("さんちーむ", 0).any { it.end > 2 })
    }

    @Test
    fun geminationAndRendakuInsideNumber() {
        assertEquals(setOf("300", "三百"), surfaces("さんびゃく"))
        assertEquals(setOf("600", "六百"), surfaces("ろっぴゃく"))
        assertEquals(setOf("3000", "三千"), surfaces("さんぜん"))
        assertEquals(setOf("8000", "八千"), surfaces("はっせん"))
        assertEquals(setOf("1000", "一千"), surfaces("いっせん"))
        assertEquals(setOf("1兆", "一兆"), surfaces("いっちょう"))
        assertEquals(setOf("8兆", "八兆"), surfaces("はっちょう"))
        assertEquals(setOf("6京", "六京"), surfaces("ろっけい"))
        assertEquals(setOf("1000万", "一千万"), surfaces("いっせんまん"))
        assertTrue(surfaces("さんひゃく").isEmpty())
        assertTrue(surfaces("ろっひゃく").isEmpty())
        assertTrue(surfaces("にびゃく").isEmpty())
        assertTrue(surfaces("さんせん").isEmpty())
        assertTrue(surfaces("いっまん").isEmpty())
        assertTrue(surfaces("しちじゅう").isEmpty()) // 「しち」は最後だけ
        // 濁った形は区間の先頭やほかの数の後では読まない (全59 → 1059、九全 → 9000 を出さない)
        assertTrue(NumberNodes.wordsFrom("ぜんごじゅうきゅう", 0).isEmpty())
        assertTrue(surfaces("きゅうぜん").isEmpty())
    }

    @Test
    fun weakSpansCostLikeDictionary() {
        fun cost(s: String, end: Int) = NumberNodes.wordsFrom(s, 0).filter { it.end == end }.map { it.cost }.toSet()
        assertEquals(setOf(4000), cost("くけい", 1))
        assertEquals(setOf(4000), cost("いっぽん", 2))
        assertEquals(setOf(2000), cost("にこ", 1))
        assertEquals(setOf(2000), cost("きゅう", 3))
        assertEquals(setOf(3000), cost("にじゅうし", 5))
    }

    @Test
    fun matchesPreviousBehaviorAcrossRepresentativeCorpus() {
        // 従来の実装と出力（順序・end・surface・pos・cost）が完全一致することを代表コーパスで検証する
        fun w(end: Int, surface: String, pos: Short, cost: Int) =
            NumberNodes.NumberWord(end, surface, pos, cost)

        val cases: List<Pair<String, List<NumberNodes.NumberWord>>> = listOf(
            "ぜろ" to listOf(
                w(2, "0", NumberNodes.POS_ARABIC, 2000),
                w(2, "〇", NumberNodes.POS_KANJI, 2000),
            ),
            "いちまんにせん" to listOf(
                w(2, "1", NumberNodes.POS_ARABIC, 2000),
                w(2, "一", NumberNodes.POS_KANJI, 2000),
                w(4, "1万", NumberNodes.POS_ARABIC, 6000),
                w(4, "10000", NumberNodes.POS_ARABIC, 6000),
                w(4, "一万", NumberNodes.POS_KANJI, 6000),
                w(5, "1万2", NumberNodes.POS_ARABIC, 6000),
                w(5, "10002", NumberNodes.POS_ARABIC, 6000),
                w(5, "一万二", NumberNodes.POS_KANJI, 6000),
                w(7, "1万2000", NumberNodes.POS_ARABIC, 6000),
                w(7, "12000", NumberNodes.POS_ARABIC, 6000),
                w(7, "一万二千", NumberNodes.POS_KANJI, 6000),
            ),
            "にせんじゅうご" to listOf(
                w(1, "2", NumberNodes.POS_ARABIC, 2000),
                w(1, "二", NumberNodes.POS_KANJI, 2000),
                w(3, "2000", NumberNodes.POS_ARABIC, 5000),
                w(3, "二千", NumberNodes.POS_KANJI, 5000),
                w(6, "2010", NumberNodes.POS_ARABIC, 5000),
                w(6, "二千十", NumberNodes.POS_KANJI, 5000),
                w(7, "2015", NumberNodes.POS_ARABIC, 5000),
                w(7, "二千十五", NumberNodes.POS_KANJI, 5000),
            ),
            "しじゅうに" to listOf(
                w(1, "4", NumberNodes.POS_ARABIC, 4000),
                w(1, "四", NumberNodes.POS_KANJI, 4000),
                w(4, "40", NumberNodes.POS_ARABIC, 3000),
                w(4, "四十", NumberNodes.POS_KANJI, 3000),
                w(5, "42", NumberNodes.POS_ARABIC, 3000),
                w(5, "四十二", NumberNodes.POS_KANJI, 3000),
            ),
            "よんじゅうにまんごせんろっぴゃくしち" to listOf(
                w(2, "4", NumberNodes.POS_ARABIC, 2000),
                w(2, "四", NumberNodes.POS_KANJI, 2000),
                w(5, "40", NumberNodes.POS_ARABIC, 3000),
                w(5, "四十", NumberNodes.POS_KANJI, 3000),
                w(6, "42", NumberNodes.POS_ARABIC, 3000),
                w(6, "四十二", NumberNodes.POS_KANJI, 3000),
                w(8, "42万", NumberNodes.POS_ARABIC, 7000),
                w(8, "420000", NumberNodes.POS_ARABIC, 7000),
                w(8, "四十二万", NumberNodes.POS_KANJI, 7000),
                w(9, "42万5", NumberNodes.POS_ARABIC, 7000),
                w(9, "420005", NumberNodes.POS_ARABIC, 7000),
                w(9, "四十二万五", NumberNodes.POS_KANJI, 7000),
                w(11, "42万5000", NumberNodes.POS_ARABIC, 7000),
                w(11, "425000", NumberNodes.POS_ARABIC, 7000),
                w(11, "四十二万五千", NumberNodes.POS_KANJI, 7000),
                w(13, "42万5006", NumberNodes.POS_ARABIC, 7000),
                w(13, "425006", NumberNodes.POS_ARABIC, 7000),
                w(13, "四十二万五千六", NumberNodes.POS_KANJI, 7000),
                w(16, "42万5600", NumberNodes.POS_ARABIC, 7000),
                w(16, "425600", NumberNodes.POS_ARABIC, 7000),
                w(16, "四十二万五千六百", NumberNodes.POS_KANJI, 7000),
                w(18, "42万5607", NumberNodes.POS_ARABIC, 7000),
                w(18, "425607", NumberNodes.POS_ARABIC, 7000),
                w(18, "四十二万五千六百七", NumberNodes.POS_KANJI, 7000),
            ),
            "いちおくにせんまん" to listOf(
                w(2, "1", NumberNodes.POS_ARABIC, 2000),
                w(2, "一", NumberNodes.POS_KANJI, 2000),
                w(4, "1億", NumberNodes.POS_ARABIC, 10000),
                w(4, "一億", NumberNodes.POS_KANJI, 10000),
                w(5, "1億2", NumberNodes.POS_ARABIC, 10000),
                w(5, "一億二", NumberNodes.POS_KANJI, 10000),
                w(7, "1億2000", NumberNodes.POS_ARABIC, 10000),
                w(7, "一億二千", NumberNodes.POS_KANJI, 10000),
                w(9, "1億2000万", NumberNodes.POS_ARABIC, 10000),
                w(9, "一億二千万", NumberNodes.POS_KANJI, 10000),
            ),
            "はっぴゃくえん" to listOf(
                w(2, "8", NumberNodes.POS_ARABIC, 4000),
                w(2, "八", NumberNodes.POS_KANJI, 4000),
                w(5, "800", NumberNodes.POS_ARABIC, 4000),
                w(5, "八百", NumberNodes.POS_KANJI, 4000),
            ),
            "さんびゃっかい" to listOf(
                w(2, "3", NumberNodes.POS_ARABIC, 2000),
                w(2, "三", NumberNodes.POS_KANJI, 2000),
                w(5, "300", NumberNodes.POS_ARABIC, 4000),
                w(5, "三百", NumberNodes.POS_KANJI, 4000),
            ),
            "じゅうにち" to listOf(
                w(3, "10", NumberNodes.POS_ARABIC, 3000),
                w(3, "十", NumberNodes.POS_KANJI, 3000),
            ),
            "にせんち" to listOf(
                w(1, "2", NumberNodes.POS_ARABIC, 2000),
                w(1, "二", NumberNodes.POS_KANJI, 2000),
            ),
            "にちょう" to listOf(
                w(4, "2兆", NumberNodes.POS_ARABIC, 14000),
                w(4, "二兆", NumberNodes.POS_KANJI, 14000),
            ),
            "にちょうめ" to listOf(
                w(1, "2", NumberNodes.POS_ARABIC, 2000),
                w(1, "二", NumberNodes.POS_KANJI, 2000),
            ),
            "じゅうにちょう" to listOf(
                w(3, "10", NumberNodes.POS_ARABIC, 3000),
                w(3, "十", NumberNodes.POS_KANJI, 3000),
                w(7, "12兆", NumberNodes.POS_ARABIC, 15000),
                w(7, "十二兆", NumberNodes.POS_KANJI, 15000),
            ),
            "ろくひゃく" to listOf(
                w(2, "6", NumberNodes.POS_ARABIC, 2000),
                w(2, "六", NumberNodes.POS_KANJI, 2000),
                w(5, "600", NumberNodes.POS_ARABIC, 4000),
                w(5, "六百", NumberNodes.POS_KANJI, 4000),
            ),
            "はちせん" to listOf(
                w(2, "8", NumberNodes.POS_ARABIC, 2000),
                w(2, "八", NumberNodes.POS_KANJI, 2000),
                w(4, "8000", NumberNodes.POS_ARABIC, 5000),
                w(4, "八千", NumberNodes.POS_KANJI, 5000),
            ),
        )

        for ((input, expected) in cases) {
            assertEquals("Mismatch for '$input'", expected, NumberNodes.wordsFrom(input, 0))
        }
    }
}
