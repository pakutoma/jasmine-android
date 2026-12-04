package net.pakutoma.jasmine.setting_activity.ui.setting

import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import net.pakutoma.jasmine.learning.database.LearnEntity
import net.pakutoma.jasmine.ng_word.database.NgWord
import net.pakutoma.jasmine.setting_activity.ui.user_dictionary.OtherDictFormat
import net.pakutoma.jasmine.setting_activity.ui.user_dictionary.OtherDictionaryUserWordParser
import net.pakutoma.jasmine.user_dictionary.database.UserWord
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

object DictionaryBackupCodec {

    data class DecodeResult<T>(
        val entries: List<T>,
        val skippedCount: Int,
    )

    private val gson = Gson()

    fun encodeUserWords(words: List<UserWord>): String = gson.toJson(words)

    fun decodeUserWords(json: String): DecodeResult<UserWord> {
        val root = JsonParser.parseString(json)
        if (!root.isJsonArray) {
            throw JsonParseException("User dictionary JSON must be an array")
        }
        val entries = mutableListOf<UserWord>()
        var skippedCount = 0
        for (element in root.asJsonArray) {
            if (element == null || !element.isJsonObject) {
                skippedCount++
                continue
            }
            val parsed = runCatching { gson.fromJson(element, UserWord::class.java) }.getOrNull()
            val word = asNullableString(parsed?.word)
            val reading = asNullableString(parsed?.reading)
            if (parsed == null || word.isNullOrBlank() || reading.isNullOrBlank()) {
                skippedCount++
                continue
            }
            entries.add(
                UserWord(
                    id = 0,
                    word = word,
                    reading = reading,
                    posIndex = parsed.posIndex,
                    posScore = parsed.posScore,
                )
            )
        }
        return DecodeResult(entries = entries, skippedCount = skippedCount)
    }

    fun decodeTextWithCharsetGuess(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""

        fun startsWith(vararg signature: Int): Boolean {
            if (bytes.size < signature.size) return false
            for (index in signature.indices) {
                if (bytes[index].toInt() and 0xFF != signature[index]) return false
            }
            return true
        }

        val text = when {
            startsWith(0xEF, 0xBB, 0xBF) -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            startsWith(0xFF, 0xFE) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            startsWith(0xFE, 0xFF) -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            bytes.count { it == 0.toByte() } > bytes.size / 10 -> String(bytes, Charsets.UTF_16LE)
            else -> decodeStrictOrFallback(bytes, Charsets.UTF_8, Charset.forName("Shift_JIS"))
        }
        return text.removePrefix("\uFEFF")
    }

    fun decodeOtherDictionaryBytes(bytes: ByteArray, format: OtherDictFormat): List<UserWord> {
        val text = decodeTextWithCharsetGuess(bytes)
        return OtherDictionaryUserWordParser.parse(text, format)
    }

    fun encodeLearnedCandidates(entries: List<LearnEntity>): String = gson.toJson(entries)

    fun encodeNgWords(words: List<NgWord>): String = gson.toJson(words)

    fun decodeNgWords(json: String): DecodeResult<NgWord> {
        val root = JsonParser.parseString(json)
        if (!root.isJsonArray) {
            throw JsonParseException("NG word dictionary JSON must be an array")
        }
        val entries = mutableListOf<NgWord>()
        var skippedCount = 0
        for (element in root.asJsonArray) {
            if (element == null || !element.isJsonObject) {
                skippedCount++
                continue
            }
            val parsed = runCatching { gson.fromJson(element, NgWord::class.java) }.getOrNull()
            val yomi = asNullableString(parsed?.yomi)
            val tango = asNullableString(parsed?.tango)
            if (parsed == null || yomi.isNullOrBlank() || tango.isNullOrBlank()) {
                skippedCount++
                continue
            }
            entries.add(
                NgWord(
                    yomi = yomi,
                    tango = tango,
                )
            )
        }
        return DecodeResult(entries = entries, skippedCount = skippedCount)
    }

    private fun asNullableString(value: Any?): String? = value as? String

    private fun decodeStrictOrFallback(
        bytes: ByteArray,
        primary: Charset,
        fallback: Charset,
    ): String {
        return try {
            primary.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: Exception) {
            String(bytes, fallback)
        }
    }
}
