package net.pakutoma.jasmine.learning

import net.pakutoma.jasmine.converter.TestEngineFactory
import net.pakutoma.jasmine.converter.engine.KanaKanjiEngine
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KnownDictionaryWordLookupTest {

    @Test
    fun uninitializedEngineSafelyHandlesLookupAndNumberWords() {
        val engine = KanaKanjiEngine()
        assertFalse(engine.isKnownDictionaryWord("", "貴社"))
        assertFalse(engine.isKnownDictionaryWord("きしゃ", ""))
        assertFalse(engine.isKnownDictionaryWord("きしゃ", "貴社"))
        assertTrue(engine.isKnownDictionaryWord("にせんじゅうご", "2015"))
    }

    @Test
    fun bundledEngineClassifiesSystemSymbolNumberAsKnownAndUnknownCompoundsAsUnknown() {
        val engine = TestEngineFactory.create()

        // システム辞書に単一語として存在する同音異義語・一般語
        assertTrue(engine.isKnownDictionaryWord("きしゃ", "貴社"))
        assertTrue(engine.isKnownDictionaryWord("きしゃ", "記者"))
        assertTrue(engine.isKnownDictionaryWord("にほん", "日本"))

        // 漢字を開く対象となる代表的なひらがな語
        assertTrue(engine.isKnownDictionaryWord("ありがとう", "ありがとう"))
        assertTrue(engine.isKnownDictionaryWord("こと", "こと"))
        assertTrue(engine.isKnownDictionaryWord("できる", "できる"))
        assertTrue(engine.isKnownDictionaryWord("わかる", "わかる"))
        assertTrue(engine.isKnownDictionaryWord("いい", "いい"))
        assertTrue(engine.isKnownDictionaryWord("い", "い"))

        // 格子記号辞書に存在する語
        assertTrue(engine.isKnownDictionaryWord("あんど", "＆"))
        assertTrue(engine.isKnownDictionaryWord("から", "〜"))

        // 数詞（NumberNodes）に存在する語
        assertTrue(engine.isKnownDictionaryWord("にせんじゅうご", "2015"))
        assertTrue(engine.isKnownDictionaryWord("にせんじゅうご", "二千十五"))

        // 単一語として存在しない未知語・未知複合語・複数文節
        assertFalse(engine.isKnownDictionaryWord("しうんすみか", "紫雲清夏"))
        assertFalse(engine.isKnownDictionaryWord("きしゃとあさ", "貴社と朝"))
        assertFalse(engine.isKnownDictionaryWord("じゃすみん", "jasmine"))
    }
}
