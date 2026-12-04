package net.pakutoma.jasmine.setting_activity.ui.setting

import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import net.pakutoma.jasmine.learning.database.LearnEntity
import net.pakutoma.jasmine.ng_word.database.NgWord
import net.pakutoma.jasmine.setting_activity.ui.user_dictionary.OtherDictFormat
import net.pakutoma.jasmine.user_dictionary.database.UserWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class DictionaryBackupCodecTest {

    @Test
    fun userWordsRoundTripResetsIdsAndPreservesFields() {
        val original = listOf(
            UserWord(id = 42, word = "Jasmine", reading = "じゃすみん", posIndex = 0, posScore = 4000),
            UserWord(id = 99, word = "日本語入力", reading = "にほんごにゅうりょく", posIndex = 1, posScore = 5000),
        )

        val encoded = DictionaryBackupCodec.encodeUserWords(original)
        val decoded = DictionaryBackupCodec.decodeUserWords(encoded)

        assertEquals(0, decoded.skippedCount)
        assertEquals(2, decoded.entries.size)
        assertEquals(0, decoded.entries[0].id)
        assertEquals("Jasmine", decoded.entries[0].word)
        assertEquals("じゃすみん", decoded.entries[0].reading)
        assertEquals(0, decoded.entries[0].posIndex)
        assertEquals(4000, decoded.entries[0].posScore)
        assertEquals(0, decoded.entries[1].id)
        assertEquals("日本語入力", decoded.entries[1].word)
        assertEquals("にほんごにゅうりょく", decoded.entries[1].reading)
        assertEquals(1, decoded.entries[1].posIndex)
        assertEquals(5000, decoded.entries[1].posScore)
    }

    @Test
    fun decodeUserWordsSkipsInvalidEntriesAndPreservesSurroundingWhitespace() {
        val json = """
            [
              {"id": 1, "word": "　全角スペース付き単語　", "reading": " じゃすみん ", "posIndex": 2, "posScore": 4500},
              {"id": 2, "word": "   ", "reading": "くうはく", "posIndex": 0, "posScore": 4000},
              {"id": 3, "word": "空読み", "reading": "　", "posIndex": 0, "posScore": 4000},
              {"id": 4, "word": "欠落"},
              null,
              "invalid-element",
              {"id": 5, "word": "有効", "reading": "ゆうこう", "posIndex": 0, "posScore": 3000}
            ]
        """.trimIndent()

        val decoded = DictionaryBackupCodec.decodeUserWords(json)

        assertEquals(5, decoded.skippedCount)
        assertEquals(2, decoded.entries.size)
        assertEquals("　全角スペース付き単語　", decoded.entries[0].word)
        assertEquals(" じゃすみん ", decoded.entries[0].reading)
        assertEquals(0, decoded.entries[0].id)
        assertEquals("有効", decoded.entries[1].word)
        assertEquals("ゆうこう", decoded.entries[1].reading)
    }

    @Test(expected = JsonParseException::class)
    fun decodeUserWordsRejectsMalformedJson() {
        DictionaryBackupCodec.decodeUserWords("{invalid")
    }

    @Test(expected = JsonParseException::class)
    fun decodeUserWordsRejectsNonArrayJson() {
        DictionaryBackupCodec.decodeUserWords("""{"word":"a","reading":"b"}""")
    }

    @Test
    fun otherDictionaryImportSupportsUtf8Utf16LeAndShiftJis() {
        val googleTsv = "じゃすみん\tJasmine\t名詞\n"
        val utf8Words = DictionaryBackupCodec.decodeOtherDictionaryBytes(
            bytes = googleTsv.toByteArray(Charsets.UTF_8),
            format = OtherDictFormat.GOOGLE_JP_INPUT,
        )
        assertEquals(1, utf8Words.size)
        assertEquals("じゃすみん", utf8Words[0].reading)
        assertEquals("Jasmine", utf8Words[0].word)

        val msImeTsv = "日本語\tにほんご\t名詞\n"
        val utf16LeWithBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            msImeTsv.toByteArray(Charsets.UTF_16LE)
        val utf16Words = DictionaryBackupCodec.decodeOtherDictionaryBytes(
            bytes = utf16LeWithBom,
            format = OtherDictFormat.MICROSOFT_IME,
        )
        assertEquals(1, utf16Words.size)
        assertEquals("にほんご", utf16Words[0].reading)
        assertEquals("日本語", utf16Words[0].word)

        val shiftJisBytes = "かな\t仮名\t名詞\n".toByteArray(Charset.forName("Shift_JIS"))
        val shiftJisWords = DictionaryBackupCodec.decodeOtherDictionaryBytes(
            bytes = shiftJisBytes,
            format = OtherDictFormat.AUTO,
        )
        assertEquals(1, shiftJisWords.size)
        assertEquals("かな", shiftJisWords[0].reading)
        assertEquals("仮名", shiftJisWords[0].word)
    }

    @Test
    fun encodeLearnedCandidatesProducesJsonArrayWithExpectedFields() {
        val original = listOf(
            LearnEntity(
                id = 7,
                input = "きょう",
                out = "今日",
                score = 1234,
                usageCount = 1,
                lastUsedAt = 1_700_000_000L,
            ),
            LearnEntity(
                id = 8,
                input = "あした",
                out = "明日",
                score = 2000,
                usageCount = 5,
                lastUsedAt = 1_700_000_100L,
                isPhrase = true,
            ),
        )

        val encoded = DictionaryBackupCodec.encodeLearnedCandidates(original)
        val jsonArray = JsonParser.parseString(encoded).asJsonArray

        assertEquals(2, jsonArray.size())
        assertEquals("きょう", jsonArray[0].asJsonObject["input"].asString)
        assertEquals("今日", jsonArray[0].asJsonObject["out"].asString)
        assertEquals(1234, jsonArray[0].asJsonObject["score"].asInt)
        assertEquals("あした", jsonArray[1].asJsonObject["input"].asString)
        assertEquals("明日", jsonArray[1].asJsonObject["out"].asString)
        assertEquals(5, jsonArray[1].asJsonObject["usageCount"].asInt)
        assertTrue(jsonArray[1].asJsonObject["isPhrase"].asBoolean)
    }

    @Test
    fun ngWordsRoundTripResetsIdAndPreservesEntries() {
        val original = listOf(
            NgWord(id = 10, yomi = "てすと", tango = "テスト"),
            NgWord(id = 11, yomi = "えぬじー", tango = "NG"),
        )

        val encoded = DictionaryBackupCodec.encodeNgWords(original)
        val decoded = DictionaryBackupCodec.decodeNgWords(encoded)

        assertEquals(0, decoded.skippedCount)
        assertEquals(2, decoded.entries.size)
        assertEquals(0, decoded.entries[0].id)
        assertEquals("てすと", decoded.entries[0].yomi)
        assertEquals("テスト", decoded.entries[0].tango)
        assertEquals(0, decoded.entries[1].id)
        assertEquals("えぬじー", decoded.entries[1].yomi)
        assertEquals("NG", decoded.entries[1].tango)
    }

    @Test
    fun decodeNgWordsSkipsInvalidEntriesAndPreservesSurroundingWhitespace() {
        val json = """
            [
              {"id": 10, "yomi": " てすと ", "tango": "　テスト　"},
              {"id": 11, "yomi": "", "tango": "空読み"},
              {"id": 12, "yomi": "くうはく", "tango": "　 "},
              {"id": 13, "yomi": "欠落"},
              null,
              123,
              {"id": 14, "yomi": "えぬじー", "tango": "NG"}
            ]
        """.trimIndent()

        val decoded = DictionaryBackupCodec.decodeNgWords(json)

        assertEquals(5, decoded.skippedCount)
        assertEquals(2, decoded.entries.size)
        assertEquals(" てすと ", decoded.entries[0].yomi)
        assertEquals("　テスト　", decoded.entries[0].tango)
        assertEquals("えぬじー", decoded.entries[1].yomi)
        assertEquals("NG", decoded.entries[1].tango)
    }

    @Test(expected = JsonParseException::class)
    fun decodeNgWordsRejectsMalformedJson() {
        DictionaryBackupCodec.decodeNgWords("not-json")
    }
}
